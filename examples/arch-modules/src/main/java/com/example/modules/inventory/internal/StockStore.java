package com.example.modules.inventory.internal;

public class StockStore {

	public int quantity(String item) {
		return item.isEmpty() ? 0 : 1;
	}

}
