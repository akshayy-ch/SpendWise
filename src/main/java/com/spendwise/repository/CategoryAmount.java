package com.spendwise.repository;

import java.math.BigDecimal;

/** Aggregate amount paired with the category name used by budget reporting. */
public record CategoryAmount(String categoryName, BigDecimal amount) {
}
