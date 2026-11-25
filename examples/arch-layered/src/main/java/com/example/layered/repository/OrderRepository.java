package com.example.layered.repository;

import java.util.List;

import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

	public List<String> findAll() {
		return List.of("order-1");
	}

}
