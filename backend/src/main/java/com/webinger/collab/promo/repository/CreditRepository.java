package com.webinger.collab.promo.repository;

import com.webinger.collab.promo.domain.Credit;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CreditRepository extends JpaRepository<Credit, Long> {
    @Query("select coalesce(sum(c.deltaCents), 0) from Credit c where c.userId = :userId")
    long balanceOf(@Param("userId") Long userId);

    @Query("select coalesce(sum(c.deltaCents), 0) from Credit c where c.orderRef = :orderRef")
    long sumForOrder(@Param("orderRef") String orderRef);

    List<Credit> findByUserIdOrderByCreatedAtDescIdDesc(Long userId);
}
