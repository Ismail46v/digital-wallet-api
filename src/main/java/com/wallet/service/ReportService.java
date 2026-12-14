package com.wallet.service;

import com.wallet.dto.response.CategorySummaryResponse;
import com.wallet.dto.response.MonthlyReportResponse;
import com.wallet.exception.InvalidRequestException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.repository.TransactionRepository;
import com.wallet.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReportService {

    private final UserRepository userRepository;
    private final TransactionRepository transactionRepository;

    public MonthlyReportResponse getMonthlyReport(Long userId, int year, int month) {
        if (year < 2000 || year > 2100) {
            throw new InvalidRequestException("Year must be between 2000 and 2100");
        }
        if (month < 1 || month > 12) {
            throw new InvalidRequestException("Month must be between 1 and 12");
        }
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User", userId);
        }

        YearMonth ym = YearMonth.of(year, month);
        Instant from = ym.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = ym.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        List<CategorySummaryResponse> breakdown =
                transactionRepository.findMonthlyCategorySummary(userId, from, to);

        return new MonthlyReportResponse(userId, year, month, breakdown);
    }
}