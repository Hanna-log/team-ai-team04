package com.example.modules.order;

import com.example.modules.inventory.internal.StockStore;

/** 일부러 어긴 코드: order 모듈이 inventory 모듈의 internal 패키지를 바로 써요. */
public class ShortcutOrderService {

	private final StockStore stockStore = new StockStore();

	public boolean place(String item) {
		return stockStore.quantity(item) > 0;
	}

}
