package com.webinger.collab.promo.repository;

import com.webinger.collab.promo.domain.PromoRedemption;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromoRedemptionRepository extends JpaRepository<PromoRedemption, Long> {
    List<PromoRedemption> findByCodeIdAndStatus(Long codeId, String status);

    boolean existsByCodeIdAndBrandUserIdAndStatus(Long codeId, Long brandUserId, String status);

    List<PromoRedemption> findByOrderIdAndStatus(Long orderId, String status);
}
