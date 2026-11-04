package com.capitalone.payrecon.casemgmt.repository;

import com.capitalone.payrecon.casemgmt.domain.CaseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CaseRepository extends JpaRepository<CaseEntity, String> {
    List<CaseEntity> findByMerchantId(String merchantId);
    List<CaseEntity> findByStatus(CaseEntity.CaseStatus status);
}
