package com.example.jpa.repository;

import com.example.jpa.domain.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;

/** 일부러 만든 N+1: 주문을 읽은 뒤 고객을 주문마다 한 번씩 따로 읽어요. */
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {
}
