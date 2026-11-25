package com.example.layered.controller;

import com.example.layered.service.OrderService;
import org.springframework.stereotype.Controller;

@Controller
public class OrderController {

	private final OrderService orderService;

	public OrderController(OrderService orderService) {
		this.orderService = orderService;
	}

	public int count() {
		return orderService.count();
	}

}
