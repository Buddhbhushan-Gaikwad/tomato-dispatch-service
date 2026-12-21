package com.tomato.order.entity;

import java.math.BigDecimal;

import com.tomato.menu.entity.MenuItem;
import jakarta.persistence.*;

@Entity
@Table(name = "order_item")
public class OrderItem {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id")
	private OrderRecord order;
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "menu_item_id")
	private MenuItem menuItem;
	@Column(name = "item_name_snapshot", nullable = false)
	private String itemNameSnapshot;
	@Column(nullable = false)
	private int quantity;
	@Column(name = "unit_price_snapshot", nullable = false, precision = 12, scale = 2)
	private BigDecimal unitPriceSnapshot;
	@Column(name = "line_subtotal", nullable = false, precision = 12, scale = 2)
	private BigDecimal lineSubtotal;

	protected OrderItem() {}
	public OrderItem(OrderRecord order, MenuItem item, int quantity) {
		this.order = order;
		this.menuItem = item;
		this.itemNameSnapshot = item.getName();
		this.quantity = quantity;
		this.unitPriceSnapshot = item.getUnitPrice();
		this.lineSubtotal = item.getUnitPrice().multiply(BigDecimal.valueOf(quantity))
				.setScale(2, java.math.RoundingMode.HALF_UP);
	}
	public Long getId() { return id; }
	public MenuItem getMenuItem() { return menuItem; }
	public String getItemNameSnapshot() { return itemNameSnapshot; }
	public int getQuantity() { return quantity; }
	public BigDecimal getUnitPriceSnapshot() { return unitPriceSnapshot; }
	public BigDecimal getLineSubtotal() { return lineSubtotal; }
}
