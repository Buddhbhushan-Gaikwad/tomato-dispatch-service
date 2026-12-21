package com.tomato.rider.dto;

import java.math.BigDecimal;
import jakarta.validation.constraints.NotNull;

public record LocationRequest(@NotNull BigDecimal lat, @NotNull BigDecimal lng) {}
