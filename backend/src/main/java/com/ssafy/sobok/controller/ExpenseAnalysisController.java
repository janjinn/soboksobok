package com.ssafy.sobok.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ssafy.sobok.dto.ApiResponse;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ImageValidationRequest;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ImageValidationResponse;
import com.ssafy.sobok.service.ExpenseAnalysisService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.ssafy.sobok.dto.ExpenseAnalysisDtos.ExpenseAnalysisResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.http.CacheControl;

import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiStatusResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import com.ssafy.sobok.security.SobokPrincipal;
import java.util.List;

import com.ssafy.sobok.dto.ExpenseAnalysisDtos.CategoryAssignment;

@RestController
@RequestMapping("/api/expenses")
@Tag(
    name = "AI 지출 자동 등록",
    description = "이미지 업로드, 검증 및 AI 분석 API"
)
public class ExpenseAnalysisController {

    private final ExpenseAnalysisService expenseAnalysisService;

    public ExpenseAnalysisController(
            ExpenseAnalysisService expenseAnalysisService) {

        this.expenseAnalysisService =
                expenseAnalysisService;
    }
    
    @Operation(
    	    summary = "AI 이미지 분석 사용 가능 상태 조회",
    	    description = """
    	        GMS 설정 및 최근 호출 제한 상태를 확인합니다.
    	        외부 GMS API를 호출하지 않습니다.
    	        """
    	)
    	@GetMapping("/ai-status")
    	public ResponseEntity<ApiResponse<AiStatusResponse>>
    	        getAiStatus() {

    	    AiStatusResponse status =
    	            expenseAnalysisService.getAiStatus();

    	    return ResponseEntity.ok()

    	            // 이전 AI 상태가 캐시에 남지 않도록 설정
    	            .cacheControl(CacheControl.noStore())

    	            .body(
    	                ApiResponse.ok(
    	                    "AI 사용 상태 조회 완료",
    	                    status
    	                )
    	            );
    	}

    @Operation(
        summary = "지출 이미지 업로드 및 검증",
        description = """
            [F101, F102]

            영수증, 카드 결제내역, 결제 문자 이미지 업로드

            - JPG, JPEG, PNG 형식만 지원
            - 최대 파일 용량: 10MB
            - 최대 이미지 픽셀 수: 2,500만
            - 로그인 필요
            - 이미지 영구 저장 및 DB 저장하지 않음
            """,

        // Swagger의 multipart 요청 명세 직접 지정
        requestBody = @RequestBody(
            required = true,
            content = @Content(
                mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                schema = @Schema(
                    implementation = ImageValidationRequest.class
                )
            )
        )
    )

    @Parameter(
        name = "X-CSRF-TOKEN",
        in = ParameterIn.HEADER,
        required = true,
        description = "CSRF 토큰 조회 API에서 발급받은 값"
    )

    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200",
            description = "이미지 검증 성공"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "400",
            description = "잘못되거나 손상된 이미지"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "401",
            description = "인증되지 않은 사용자"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "403",
            description = "접근 권한 또는 CSRF 검증 실패"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "413",
            description = "파일 용량 초과"
        ),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "415",
            description = "지원하지 않는 파일 형식"
        )
    })

    @PostMapping(
        value = "/validate-image",
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<ApiResponse<ImageValidationResponse>>
            validateImage(

                @Parameter(hidden = true)
                @RequestPart("image")
                MultipartFile image,

                @Parameter(hidden = true)
                @RequestPart("sourceType")
                String sourceType

    ) {

        ImageValidationResponse result =
                expenseAnalysisService.validateImage(
                        image,
                        sourceType
                );

        return ResponseEntity.ok(
                ApiResponse.ok(
                        "이미지 검증이 완료되었습니다.",
                        result
                )
        );
    }
    
    @Operation(
    	    summary = "지출 이미지 AI 분석",
    	    description = """
    	        [F103, F104, F105]

    	        영수증, 카드 결제내역, 결제 문자 이미지를 분석합니다.

    	        - 이미지 파일 검증 후 GPT API 1회 호출
    	        - 상호명, 거래 일시, 총 결제 금액 추출
    	        - 영수증인 경우 상품별 정보 추출
    	        - AI 인식 수준 및 검증 결과 반환
    	        - 거래 데이터 및 이미지 영구 저장하지 않음
    	        """,

    	    requestBody = @RequestBody(
    	        required = true,
    	        content = @Content(
    	            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
    	            schema = @Schema(
    	                implementation = ImageValidationRequest.class
    	            )
    	        )
    	    )
    	)

    	@Parameter(
    	    name = "X-CSRF-TOKEN",
    	    in = ParameterIn.HEADER,
    	    required = true,
    	    description = "로그인 후 발급받은 CSRF 토큰"
    	)

    	@ApiResponses({

    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	        responseCode = "200",
    	        description = "AI 이미지 분석 완료"
    	    ),

    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	        responseCode = "400",
    	        description = "잘못된 이미지 또는 등록 방식"
    	    ),

    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	        responseCode = "401",
    	        description = "인증되지 않은 사용자"
    	    ),

    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	        responseCode = "403",
    	        description = "접근 권한 또는 CSRF 검증 실패"
    	    ),

    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	        responseCode = "413",
    	        description = "파일 용량 초과"
    	    ),

    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	        responseCode = "415",
    	        description = "지원하지 않는 이미지 형식"
    	    ),

    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	        responseCode = "502",
    	        description = "GMS 호출 또는 AI 응답 처리 실패"
    	    ),
    	    
    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	    	    responseCode = "503",
    	    	    description = "AI 기능 비활성화, 연결 오류 또는 사용량 제한"
    	    ),
    	    
    	    @io.swagger.v3.oas.annotations.responses.ApiResponse(
    	    	    responseCode = "409",
    	    	    description = "기본 기타 카테고리 설정 누락"
    	    	)
    	    
    	})

    	@PostMapping(
    	    value = "/analyze",
    	    consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    	)
	    public ResponseEntity<ApiResponse<ExpenseAnalysisResponse>>
	    analyzeImage(
	
	        @Parameter(hidden = true)
	        @RequestPart("image")
	        MultipartFile image,
	
	        @Parameter(hidden = true)
	        @RequestPart("sourceType")
	        String sourceType,
	
	        // 추가: 현재 로그인한 사용자 정보
	        @Parameter(hidden = true)
	        @AuthenticationPrincipal
	        SobokPrincipal principal
	
	) {
	
		// 현재 로그인한 사용자의 ID
		Long userId = principal.getUserId();
		
		ExpenseAnalysisResponse result =
		        expenseAnalysisService.analyzeImage(
		
		            image,
		
		            sourceType,
		
		            userId
		        );
		
		return ResponseEntity.ok(
		
		        ApiResponse.ok(
		
		            "이미지 분석이 완료되었습니다.",
		
		            result
		        )
		);
	}
    
    @Operation(
    	    summary = "AI 분석 결과 수정용 카테고리 조회",
    	    description = """
    	        로그인한 사용자가 사용할 수 있는
    	        기본 및 사용자 정의 카테고리를 조회합니다.

    	        사용자별 기본 소비 유형을 함께 반환합니다.

    	        GMS API를 호출하지 않습니다.
    	        """
    	)

    	@GetMapping("/analysis-categories")
    	public ResponseEntity<
    	        ApiResponse<List<CategoryAssignment>>>
    	        getReviewCategories(

    	            @Parameter(hidden = true)
    	            @AuthenticationPrincipal
    	            SobokPrincipal principal

    	) {

    	    List<CategoryAssignment> categories =
    	            expenseAnalysisService.getReviewCategories(
    	                    principal.getUserId()
    	            );

    	    return ResponseEntity.ok()

    	            .cacheControl(CacheControl.noStore())

    	            .body(
    	                ApiResponse.ok(
    	                    "카테고리 조회가 완료되었습니다.",
    	                    categories
    	                )
    	            );
    	}
}