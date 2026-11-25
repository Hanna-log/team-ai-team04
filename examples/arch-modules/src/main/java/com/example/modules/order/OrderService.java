package com.example.modules.order;

import com.example.modules.inventory.InventoryService;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

	private final InventoryService inventoryService;

	public OrderService(InventoryService inventoryService) {
		this.inventoryService = inventoryService;
	}

	public boolean place(String item) {
		return inventoryService.inStock(item);
	}

}
