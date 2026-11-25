package com.example.modules.inventory;

import com.example.modules.inventory.internal.StockStore;
import org.springframework.stereotype.Service;

@Service
public class InventoryService {

	private final StockStore stockStore = new StockStore();

	public boolean inStock(String item) {
		return stockStore.quantity(item) > 0;
	}

}
