package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import javax.sql.DataSource;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.service.SavingsReportSchema;

class SavingsReportSchemaTests {
    @Test void databaseFailureDoesNotPreventStartupAndRequestsReceiveAnActionableError() throws Exception {
        var dataSource=mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("fixture connection denied"));
        var schema=new SavingsReportSchema(dataSource);
        assertDoesNotThrow(schema::initialize);
        var error=assertThrows(ApiException.class,schema::ensureReady);
        assertEquals("REPORT_SCHEMA_REQUIRED",error.getCode());
        assertTrue(error.getMessage().contains("서버를 재시작"));
        assertFalse(error.getMessage().contains("fixture connection denied"));
    }
}
