package com.example.layered.service;

import com.example.layered.repository.OrderRepository;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

	private final OrderRepository orderRepository;

	public OrderService(OrderRepository orderRepository) {
		this.orderRepository = orderRepository;
	}

	public int count() {
		return orderRepository.findAll().size();
	}

}
