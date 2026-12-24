package com.ssafy.sobok.controller;

import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.*;
import org.springframework.jdbc.BadSqlGrammarException;
import jakarta.validation.Valid;
import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.SavingsReportDtos.*;
import com.ssafy.sobok.security.SobokPrincipal;
import com.ssafy.sobok.service.SavingsReportOrchestrator;
import com.ssafy.sobok.service.SavingsReportSchema;

@RestController
@RequestMapping("/api/savings-reports")
public class SavingsReportController {
    private final SavingsReportOrchestrator reports;
    private final SavingsReportSchema schema;
    public SavingsReportController(SavingsReportOrchestrator reports,SavingsReportSchema schema) { this.reports=reports;this.schema=schema; }
    @PostMapping
    public ResponseEntity<ApiResponse<View>> generate(@AuthenticationPrincipal SobokPrincipal user,@Valid @RequestBody GenerateRequest body) {
        schema.ensureReady();
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(ApiResponse.ok("절약 리포트 생성 요청을 처리했습니다.",reports.generate(user.getUserId(),body.month())));
    }
    @GetMapping
    public ResponseEntity<ApiResponse<Availability>> latest(@AuthenticationPrincipal SobokPrincipal user,@RequestParam String month) {
        schema.ensureReady();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok("저장된 리포트와 변경 여부를 확인했습니다.",reports.latest(user.getUserId(),month)));
    }
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<View>> get(@AuthenticationPrincipal SobokPrincipal user,@PathVariable String id) {
        schema.ensureReady();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok("절약 리포트 상태입니다.",reports.get(user.getUserId(),id)));
    }
    @PutMapping("/{id}/quiz/{questionId}/answer")
    public ApiResponse<View> answer(@AuthenticationPrincipal SobokPrincipal user,@PathVariable String id,@PathVariable String questionId,@Valid @RequestBody AnswerRequest body) {
        schema.ensureReady();
        return ApiResponse.ok("소비 회고를 저장했습니다.",reports.answer(user.getUserId(),id,questionId,body.choice()));
    }
    @ExceptionHandler(BadSqlGrammarException.class)
    public ResponseEntity<ApiResponse<Void>> schema(BadSqlGrammarException error) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiResponse.fail("REPORT_SCHEMA_REQUIRED","리포트 기능의 데이터 설정이 완료되지 않았습니다. 관리자에게 문의해주세요. 기본 소비 정보는 계속 확인할 수 있습니다."));
    }
}
