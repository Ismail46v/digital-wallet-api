package com.wallet.controller;

import com.wallet.dto.response.MonthlyReportResponse;
import com.wallet.exception.ErrorResponse;
import com.wallet.service.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Reports", description = "Analytical reports aggregated by category, transaction type and currency")
@RestController
@RequestMapping("/api/v1/users/{userId}/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @Operation(summary = "Monthly analytical report by category",
            description = "Aggregates COMPLETED transactions for the user in the given UTC calendar month, "
                    + "grouped by category, transaction type and currency.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Monthly report generated"),
            @ApiResponse(responseCode = "400", description = "Invalid year or month parameter",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404", description = "User not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/monthly")
    public MonthlyReportResponse getMonthlyReport(
            @Parameter(description = "User id", required = true) @PathVariable Long userId,
            @Parameter(description = "Calendar year (2000-2100)", required = true, example = "2026")
            @RequestParam @Min(2000) @Max(2100) int year,
            @Parameter(description = "Calendar month (1-12)", required = true, example = "11")
            @RequestParam @Min(1) @Max(12) int month) {
        return reportService.getMonthlyReport(userId, year, month);
    }
}