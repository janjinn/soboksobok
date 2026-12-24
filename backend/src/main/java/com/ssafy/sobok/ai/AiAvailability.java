package com.ssafy.sobok.ai;

import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.ssafy.sobok.dto.ExpenseAnalysisDtos.AiStatusResponse;
import com.ssafy.sobok.exception.ApiException;

@Component
public class AiAvailability {

    private final boolean enabled;
    private final boolean configured;

    // GMS 오류 발생 후 일시적인 호출 제한 상태
    private volatile Pause pause;

    private record Pause(
            String code,
            String message,
            Instant until
    ) {}

    public AiAvailability(

            @Value("${sobok.ai.enabled:true}")
            boolean enabled,

            @Value("${GMS_KEY:}")
            String gmsKey,

            @Value("${GMS_BASE_URL:}")
            String gmsBaseUrl,

            @Value("${spring.ai.openai.chat.options.model}")
            String gmsModel

    ) {

        this.enabled = enabled;

        // 실제 GMS 연결에 필요한 환경변수가 모두 있는지 확인
        this.configured =

                StringUtils.hasText(gmsKey)

                && !"__GMS_NOT_CONFIGURED__".equals(gmsKey)

                && StringUtils.hasText(gmsBaseUrl)

                && StringUtils.hasText(gmsModel);
    }


    // AI 사용 가능 상태 조회
    public AiStatusResponse getStatus() {

        // 1. 관리자가 AI 기능을 비활성화한 경우
        if (!enabled) {

            return new AiStatusResponse(
                    false,
                    "AI_DISABLED",
                    "현재 AI 기능이 비활성화되어 있습니다. "
                    + "수기 입력을 이용해주세요."
            );
        }

        // 2. GMS 환경변수가 설정되지 않은 경우
        if (!configured) {

            return new AiStatusResponse(
                    false,
                    "AI_NOT_CONFIGURED",
                    "현재 AI 이미지 분석을 이용할 수 없습니다. "
                    + "수기 입력을 이용해주세요."
            );
        }

        // 3. 최근 GMS 오류로 호출이 제한된 경우
        Pause current = pause;

        if (current != null
                && Instant.now().isBefore(current.until())) {

            return new AiStatusResponse(
                    false,
                    current.code(),
                    current.message()
            );
        }

        // 4. AI 사용 가능 상태
        return new AiStatusResponse(
                true,
                "AI_AVAILABLE",
                "AI 이미지 분석을 이용할 수 있습니다."
        );
    }


    // AI 요청 전에 호출 가능 상태인지 확인
    public void requireAvailable() {

        AiStatusResponse status = getStatus();

        if (!status.available()) {

            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    status.code(),
                    status.message()
            );
        }
    }


    // GMS 오류 발생 시 일정 시간 동안 추가 호출 차단
    public void pause(
            String code,
            String message,
            long seconds) {

        this.pause = new Pause(
                code,
                message,
                Instant.now().plusSeconds(seconds)
        );
    }

}
