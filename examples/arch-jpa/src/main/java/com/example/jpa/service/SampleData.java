package com.example.jpa.service;

import com.example.jpa.domain.Customer;
import com.example.jpa.domain.PurchaseOrder;
import com.example.jpa.repository.CustomerRepository;
import com.example.jpa.repository.PurchaseOrderRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;

/** 예제 데이터: 고객 20명이 주문을 하나씩 해요(N+1이면 쿼리 21번). */
@Service
public class SampleData implements ApplicationRunner {

	private final CustomerRepository customers;

	private final PurchaseOrderRepository orders;

	public SampleData(CustomerRepository customers, PurchaseOrderRepository orders) {
		this.customers = customers;
		this.orders = orders;
	}

	@Override
	public void run(ApplicationArguments args) {
		for (int i = 1; i <= 20; i++) {
			orders.save(new PurchaseOrder(customers.save(new Customer("고객" + i))));
		}
	}

}
