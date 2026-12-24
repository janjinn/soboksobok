package com.ssafy.sobok.service;

import javax.sql.DataSource;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import com.ssafy.sobok.exception.ApiException;
import java.nio.charset.StandardCharsets;

/** Additive bootstrap outside request transactions. Never modifies existing expense data. */
@Component
public class SavingsReportSchema {
    private static final Logger log=LoggerFactory.getLogger(SavingsReportSchema.class);
    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private volatile boolean ready;
    public SavingsReportSchema(DataSource dataSource) { this.dataSource=dataSource;this.jdbc=new JdbcTemplate(dataSource); }
    @PostConstruct
    public void initialize() {
        try { ensureReady(); }
        catch(ApiException error) { log.warn("Savings report schema is not ready; apply database/savings-report.sql or grant CREATE for the application database."); }
    }
    public synchronized void ensureReady() {
        if(ready) return;
        try {
            // Existing installations with a read/write-only user need no DDL permission.
            if(!exists("savings_report_jobs") || !exists("consumption_reflections")) {
                String ddl="""
                    CREATE TABLE IF NOT EXISTS savings_report_jobs (
                      sequence_id BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
                      id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
                      user_id BIGINT NOT NULL, report_month CHAR(7) NOT NULL,
                      input_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                      status VARCHAR(16) NOT NULL,snapshot_json LONGTEXT NOT NULL,result_json LONGTEXT NULL,
                      quiz_json LONGTEXT NOT NULL,error_code VARCHAR(64) NULL,
                      created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      UNIQUE KEY uq_report_snapshot(user_id,report_month,input_hash),
                      FOREIGN KEY(user_id) REFERENCES users(user_id) ON DELETE CASCADE
                    ) ENGINE=InnoDB;
                    CREATE TABLE IF NOT EXISTS consumption_reflections (
                      user_id BIGINT NOT NULL,expense_id BIGINT NOT NULL,source_month CHAR(7) NOT NULL,
                      effective_month CHAR(7) NOT NULL,choice ENUM('SATISFIED','REGRETTED','ESSENTIAL') NOT NULL,
                      answered_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      PRIMARY KEY(user_id,expense_id),INDEX idx_reflection_effective(user_id,effective_month),
                      FOREIGN KEY(user_id) REFERENCES users(user_id) ON DELETE CASCADE,
                      FOREIGN KEY(expense_id) REFERENCES expenses(expense_id) ON DELETE CASCADE
                    ) ENGINE=InnoDB;
                    """;
                new ResourceDatabasePopulator(new ByteArrayResource(ddl.getBytes(StandardCharsets.UTF_8))).execute(dataSource);
            }
            Integer sequence=jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='savings_report_jobs' AND column_name='sequence_id'",Integer.class);
            if(sequence==null || sequence==0) jdbc.execute("ALTER TABLE savings_report_jobs ADD COLUMN sequence_id BIGINT NOT NULL AUTO_INCREMENT UNIQUE");
            ready=true;
        } catch(RuntimeException error) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"REPORT_SCHEMA_REQUIRED",
                "절약 리포트 저장 공간을 준비하지 못했습니다. 서버를 재시작해주세요. 계속되면 관리자에게 DB 테이블 생성 권한을 확인해달라고 요청해주세요.");
        }
    }
    private boolean exists(String table) {
        Integer count=jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name=?",Integer.class,table);
        return count!=null && count>0;
    }
}
