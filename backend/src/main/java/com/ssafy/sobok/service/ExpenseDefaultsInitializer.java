package com.ssafy.sobok.service;

import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Additive defaults for both existing and newly initialized installations. */
@Component
public class ExpenseDefaultsInitializer {
    private final JdbcTemplate jdbc;
    public ExpenseDefaultsInitializer(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @PostConstruct
    public void initialize() {
        jdbc.update("INSERT INTO categories (name) VALUES ('할인') ON DUPLICATE KEY UPDATE category_id=category_id");
        jdbc.update("""
            INSERT INTO categories (parent_id,name,default_spending_type)
            SELECT category_id,'할인','VARIABLE' FROM categories
            WHERE user_id IS NULL AND parent_id IS NULL AND name='할인'
            ON DUPLICATE KEY UPDATE name=VALUES(name)
            """);
        jdbc.update("""
            INSERT INTO monthly_goals (user_id,goal_month,target_amount)
            SELECT DISTINCT user_id,CAST(DATE_FORMAT(spent_at,'%Y-%m-01') AS DATE),1000000
            FROM expenses WHERE transaction_type='PAYMENT'
            ON DUPLICATE KEY UPDATE goal_id=goal_id
            """);
    }
}
