package com.example.jpa.repository;

import com.example.jpa.domain.PurchaseOrder;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** 정상 코드: 주문과 고객을 한 쿼리(join)로 읽어요. */
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {

	@Override
	@EntityGraph(attributePaths = "customer")
	List<PurchaseOrder> findAll();

}
