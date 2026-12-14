package com.wallet.dto.response;

import java.util.List;

public record MonthlyReportResponse(
        Long userId,
        int year,
        int month,
        List<CategorySummaryResponse> breakdown) {
}