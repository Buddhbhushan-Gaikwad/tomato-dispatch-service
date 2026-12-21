package com.tomato.order.dto;

import java.math.BigDecimal;

public record CreateOrderResponse(Long id, String status, BigDecimal total) {}
