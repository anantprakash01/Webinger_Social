package com.webinger.collab.promo.repository;

import com.webinger.collab.promo.domain.PromoCode;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromoCodeRepository extends JpaRepository<PromoCode, Long> {
    Optional<PromoCode> findByCode(String code);

    Optional<PromoCode> findByPublicId(String publicId);

    boolean existsByCode(String code);

    List<PromoCode> findAllByOrderByCreatedAtDescIdDesc();
}
