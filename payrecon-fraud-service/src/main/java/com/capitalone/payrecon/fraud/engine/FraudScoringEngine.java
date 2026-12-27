package com.capitalone.payrecon.fraud.engine;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import com.capitalone.payrecon.domain.event.FraudScoredEvent;
import com.capitalone.payrecon.domain.event.PaymentIngestedEvent;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Synchronous in-process XGBoost GBDT inference engine powered by Microsoft ONNX Runtime.
 * Loads the exported ONNX TreeEnsembleRegressor model (models/fraud-xgboost.onnx) and scores
 * every ingested payment in sub-millisecond latency before reconciliation.
 */
@Service
public class FraudScoringEngine {

    private static final Logger log = LoggerFactory.getLogger(FraudScoringEngine.class);
    private static final double RISK_THRESHOLD = 0.75;
    private static final String MODEL_INPUT_NAME = "features";

    private final FraudFeatureExtractor featureExtractor;
    private final ResourceLoader resourceLoader;
    private final String modelLocation;

    private OrtEnvironment ortEnvironment;
    private OrtSession ortSession;

    public FraudScoringEngine(
        FraudFeatureExtractor featureExtractor,
        ResourceLoader resourceLoader,
        @Value("${payrecon.fraud.model-location:classpath:models/fraud-xgboost.onnx}") String modelLocation
    ) {
        this.featureExtractor = featureExtractor;
        this.resourceLoader = resourceLoader;
        this.modelLocation = modelLocation;
    }

    @PostConstruct
    public void loadModel() {
        try {
            Resource resource = resourceLoader.getResource(modelLocation);
            byte[] modelBytes;
            try (InputStream in = resource.getInputStream()) {
                modelBytes = in.readAllBytes();
            }
            this.ortEnvironment = OrtEnvironment.getEnvironment();
            this.ortSession = ortEnvironment.createSession(modelBytes, new OrtSession.SessionOptions());
            log.info("Loaded ONNX XGBoost fraud model from {} ({} bytes)", modelLocation, modelBytes.length);
        } catch (IOException | OrtException ex) {
            throw new IllegalStateException("Failed to initialize ONNX XGBoost fraud model from " + modelLocation, ex);
        }
    }

    @PreDestroy
    public void closeModel() {
        try {
            if (ortSession != null) {
                ortSession.close();
            }
        } catch (OrtException ex) {
            log.warn("Error closing ONNX session: {}", ex.getMessage());
        }
    }

    public FraudScoredEvent evaluate(PaymentIngestedEvent event) {
        if (ortSession == null) {
            loadModel();
        }

        FraudFeatureExtractor.FeatureVector features = featureExtractor.extract(event);
        double probability = runOnnxInference(features.toOnnxInput());

        List<String> riskFactors = new ArrayList<>();
        if (features.velocity5m() > 25.0) {
            riskFactors.add("HIGH_TRANSACTION_VELOCITY_BURST");
        }
        if (features.amountDeviationRatio() > 3.0) {
            riskFactors.add("AMOUNT_ABOVE_MERCHANT_BASELINE");
        }
        if (features.geoIpMismatch()) {
            riskFactors.add("GEO_IP_MISMATCH");
        }
        if (features.highRiskRail() && probability >= RISK_THRESHOLD) {
            riskFactors.add("CARD_NOT_PRESENT_RAIL_EXPOSURE");
        }

        boolean flagged = probability >= RISK_THRESHOLD;

        return new FraudScoredEvent(
            UUID.randomUUID().toString(),
            event.eventId(),
            event.merchantId(),
            event.transactionReference(),
            probability,
            flagged,
            riskFactors,
            Instant.now()
        );
    }

    private double runOnnxInference(float[] featureRow) {
        float[][] batch = new float[][] { featureRow };
        try (OnnxTensor inputTensor = OnnxTensor.createTensor(ortEnvironment, batch);
             OrtSession.Result result = ortSession.run(Collections.singletonMap(MODEL_INPUT_NAME, inputTensor))) {

            float[][] output = (float[][]) result.get(0).getValue();
            double prob = output[0][0];
            return Math.max(0.0, Math.min(1.0, prob));
        } catch (OrtException ex) {
            throw new IllegalStateException("ONNX XGBoost inference execution failed", ex);
        }
    }
}
