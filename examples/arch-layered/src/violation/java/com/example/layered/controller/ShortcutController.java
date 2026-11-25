package com.example.layered.controller;

import com.example.layered.repository.OrderRepository;

/** 일부러 어긴 코드: controller가 service를 건너뛰고 repository를 바로 써요. */
public class ShortcutController {

	private final OrderRepository orderRepository = new OrderRepository();

	public int count() {
		return orderRepository.findAll().size();
	}

}
