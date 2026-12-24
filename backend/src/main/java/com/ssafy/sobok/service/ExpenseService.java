package com.ssafy.sobok.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.YearMonth;
import java.time.LocalDate;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.sobok.dto.ExpenseDtos.CreateRequest;
import com.ssafy.sobok.dto.ExpenseDtos.Created;
import com.ssafy.sobok.dto.ExpenseDtos.Adjustment;
import com.ssafy.sobok.dto.ExpenseDtos.RefundItem;
import com.ssafy.sobok.dto.ExpenseDtos.Detail;
import com.ssafy.sobok.dto.ExpenseDtos.Summary;
import com.ssafy.sobok.exception.ApiException;
import com.ssafy.sobok.mapper.CategoryMapper;
import com.ssafy.sobok.mapper.ExpenseMapper;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ExpenseService {
    private static final Pattern UUID_KEY = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final com.ssafy.sobok.mapper.GoalMapper goals;
    private final ExpenseMapper expenses;
    private final CategoryMapper categories;
    private final ExpenseSaveValidator validator;
    private final ObjectMapper json;

    @Transactional(readOnly = true)
    public List<String> months(Long userId) {
        return expenses.findMonths(userId);
    }

    public List<Summary> list(Long userId, YearMonth month, String sort, Integer size) {
        if (month == null) {
            int limit = size == null ? 5 : size;
            if ((sort != null && !"createdAt,desc".equals(sort)) || limit < 1 || limit > 100) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RECENT_QUERY",
                        "최근 거래는 sort=createdAt,desc와 1~100 사이의 size를 사용해주세요.");
            }
            return expenses.findRecent(userId, limit);
        }
        if (sort != null || size != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EXPENSE_QUERY",
                    "월별 조회와 최근 등록순 조회 조건은 함께 사용할 수 없습니다.");
        }
        return expenses.findMonth(userId, month.atDay(1).atStartOfDay(),
                month.plusMonths(1).atDay(1).atStartOfDay());
    }

    @Transactional(readOnly = true)
    public Detail detail(Long userId, long expenseId) {
        var expense = requireExpense(userId, expenseId);
        return new Detail(expense,
                expense.itemCount() == 0 ? List.of() : expenses.findItems(userId, expenseId),
                expense.adjustedAmount() == 0 ? List.of() : expenses.findAdjustments(userId, expenseId));
    }

    private Summary requireExpense(Long userId, long expenseId) {
        var expense = expenses.findOne(userId, expenseId);
        if (expense == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EXPENSE_NOT_FOUND", "지출 내역을 찾지 못했어요.");
        }
        return expense;
    }

    private void lockOwner(Long userId) {
        if (categories.lockOwner(userId) == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "다시 로그인해주세요.");
        }
    }

    private Summary payment(Long userId, long expenseId) {
        lockOwner(userId);
        var row = requireExpense(userId, expenseId);
        if (!"PAYMENT".equals(row.transactionType())) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_PAYMENT", "원래 결제 건을 선택해주세요.");
        }
        return row;
    }

    private Summary editablePayment(Long userId, long expenseId) {
        var row = payment(userId, expenseId);
        if (row.adjustedAmount() != 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ADJUSTED", "환불·취소 기록을 먼저 되돌려주세요.");
        }
        return row;
    }

    @Transactional
    public long adjust(Long userId, Adjustment request) {
        long expenseId = request.originalExpenseId();
        // 같은 계정의 요청을 직렬화한 뒤 화면에서 본 잔액과 다시 비교한다.
        var row = payment(userId, expenseId);
        long remaining = row.totalAmount() - row.adjustedAmount();
        long amount = request.amount().longValueExact();
        if (remaining != request.expectedRemaining().longValueExact() || remaining <= 0) {
            throw new ApiException(HttpStatus.CONFLICT, "BALANCE_CHANGED", "남은 금액이 달라졌어요. 새로고침해주세요.");
        }
        var when = row.spentAt();
        var items = request.items();
        if ("CANCEL".equals(request.transactionType())) {
            if (row.adjustedAmount() != 0 || amount != row.totalAmount() || !items.isEmpty()) {
                throw invalidAdjustment("환불 이력이 없는 결제만 전액 취소할 수 있어요.");
            }
            items = expenses.findItems(userId, expenseId).stream()
                    .map(i -> new RefundItem(i.itemId(), BigDecimal.valueOf(i.itemAmount()))).toList();
        } else {
            var date = request.date();
            if (date == null || date.isBefore(when.toLocalDate()) || date.isAfter(LocalDate.now(ZoneId.of("Asia/Seoul")))) {
                throw invalidAdjustment("결제일부터 오늘 사이의 환불일을 선택해주세요.");
            }
            if (amount > remaining) throw invalidAdjustment("환불 가능한 금액을 초과했어요.");
            if (date.isAfter(when.toLocalDate())) when = date.atStartOfDay();
            validateRefundItems(userId, row, items, amount);
        }
        expenses.insertAdjustment(userId, expenseId, request.transactionType(), when, amount);
        long id = expenses.lastExpenseId();
        if (!items.isEmpty()) expenses.insertAdjustmentItems(id, expenseId, items);
        return id;
    }

    private void validateRefundItems(Long userId, Summary row, List<RefundItem> items, long amount) {
        if (row.itemCount() == 0 && items.isEmpty()) return;
        var balances = new HashMap<Long, Long>();
        for (var item : expenses.findItems(userId, row.expenseId())) {
            balances.put(item.itemId(), item.itemAmount() - item.adjustedAmount());
        }
        long sum = 0;
        for (var item : items) {
            Long balance = balances.remove(item.itemId());
            long value = item.amount().longValueExact();
            if (balance == null || value > balance) throw invalidAdjustment("상품과 환불 가능 금액을 확인해주세요.");
            sum += value;
        }
        if (sum != amount) throw invalidAdjustment("상품별 환불 금액 합계를 확인해주세요.");
    }

    private ApiException invalidAdjustment(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ADJUSTMENT", message);
    }

    @Transactional
    public void undo(Long userId, long expenseId, long adjustmentId) {
        payment(userId, expenseId);
        var entry = requireExpense(userId, adjustmentId);
        if (!Long.valueOf(expenseId).equals(entry.originalExpenseId()) || "PAYMENT".equals(entry.transactionType())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ADJUSTMENT_NOT_FOUND", "해당 처리 기록이 없어요.");
        }
        expenses.deleteItems(userId, adjustmentId);
        expenses.deleteExpense(userId, adjustmentId);
    }

    @Transactional
    public void update(Long userId, long expenseId, CreateRequest request) {
        var current = editablePayment(userId, expenseId);
        request = normalizeDiscounts(request);
        if (!current.sourceType().equals(request.sourceType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_MISMATCH", "등록 방식은 변경할 수 없어요.");
        }
        validator.validatePayment(userId, request);
        goals.ensureDefaultGoal(userId, request.spentAt().toLocalDate().withDayOfMonth(1));
        expenses.updateExpense(userId, expenseId, request);
        // 상품 목록 전체를 교체한다. 저장 실패 시 기존 상품까지 원상 복구된다.
        expenses.deleteItems(userId, expenseId);
        if (!request.items().isEmpty()) {
            expenses.insertItems(expenseId, request.items());
        }
    }

    @Transactional
    public void delete(Long userId, long expenseId) {
        editablePayment(userId, expenseId);
        expenses.deleteItems(userId, expenseId);
        expenses.deleteExpense(userId, expenseId);
    }

    @Transactional
    public Created create(Long userId, String requestKey, CreateRequest request) {
        String key = requestKey.toLowerCase(Locale.ROOT);
        if (!UUID_KEY.matcher(key).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key 헤더에 등록 요청 UUID를 입력해주세요.");
        }
        request = normalizeDiscounts(request);
        String hash = fingerprint(request);

        // 최초 조회 전에 같은 계정의 등록과 카테고리 변경을 직렬화한다.
        // 동시에 도착한 재시도는 첫 트랜잭션 종료 후 그 결과를 읽는다.
        lockOwner(userId);
        var previous = expenses.findRequest(userId, key);
        if (previous != null) {
            if (!hash.equals(previous.requestHash())) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                        "같은 요청 번호로 다른 지출이 이미 저장됐어요. 기존 내역을 확인해주세요.");
            }
            if (previous.expenseId() == null) {
                throw new ApiException(HttpStatus.GONE, "EXPENSE_DELETED", "이미 삭제된 지출이에요.");
            }
            return new Created(previous.expenseId(), request.items().size());
        }

        validator.validatePayment(userId, request);
        goals.ensureDefaultGoal(userId, request.spentAt().toLocalDate().withDayOfMonth(1));
        expenses.insertExpense(userId, request);
        long expenseId = expenses.lastExpenseId();
        if (!request.items().isEmpty()) {
            expenses.insertItems(expenseId, request.items());
        }
        // 거래, 상품, 재시도 기록 중 하나라도 실패하면 함께 롤백한다.
        expenses.saveRequest(userId, key, hash, expenseId);
        return new Created(expenseId, request.items().size());
    }

    private CreateRequest normalizeDiscounts(CreateRequest request) {
        if (request.items().stream().noneMatch(i -> i.itemAmount().signum() < 0)) return request;
        Long discountId = expenses.findDiscountCategory();
        if (discountId == null) throw new ApiException(HttpStatus.CONFLICT, "DISCOUNT_CATEGORY_NOT_READY", "할인 기본 카테고리를 확인해주세요. 서버를 재시작해주세요.");
        var items = request.items().stream().map(i -> i.itemAmount().signum() < 0
            ? new com.ssafy.sobok.dto.ExpenseDtos.Item(i.itemName(), i.quantity(), i.unitPrice().abs().negate(), i.itemAmount(),
                new com.ssafy.sobok.dto.ExpenseDtos.Category(discountId,"VARIABLE")) : i).toList();
        return new CreateRequest(request.sourceType(),request.transactionType(),request.confirmed(),request.merchantName(),
            request.spentAt(),request.totalAmount(),request.category(),items);
    }

    private String fingerprint(CreateRequest request) {
        try {
            byte[] bytes = json.writeValueAsBytes(request);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (JsonProcessingException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("저장 요청을 비교할 수 없습니다.", ex);
        }
    }
}
