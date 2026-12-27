package com.capitalone.payrecon.casemgmt.repository;

import com.capitalone.payrecon.casemgmt.domain.MerchantContractEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MerchantContractRepository extends JpaRepository<MerchantContractEntity, String> {
}
