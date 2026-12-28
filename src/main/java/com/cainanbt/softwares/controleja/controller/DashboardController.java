package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.dtos.dashboard.ChartDataDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.DashboardFullSummaryDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.FinancialSummaryDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.ForecastDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.MonthlyOverviewDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO;
import com.cainanbt.softwares.controleja.dtos.responses.TransactionResponseDTO;
import com.cainanbt.softwares.controleja.services.DashboardService;
import com.cainanbt.softwares.controleja.services.report.FinancialReportService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("controle_ja_api/v1/dashboard")
public class DashboardController {

    private final DashboardService service;

    private final FinancialReportService reports;

    public DashboardController(DashboardService service, FinancialReportService reports) {
        this.service = service;
        this.reports = reports;
    }

    @GetMapping("/monthly-overview")
    public ResponseEntity<MonthlyOverviewDTO> getMonthlyOverview(@RequestParam String month) {
        return ResponseEntity.ok(reports.monthlyOverview(month));
    }

    @GetMapping("/forecast")
    public ResponseEntity<ForecastDTO> getForecast() {
        return ResponseEntity.ok(reports.forecast());
    }

    @GetMapping("/purchase-simulation")
    public ResponseEntity<PurchaseSimulationDTO> simulatePurchase(
            @RequestParam BigDecimal amount,
            @RequestParam(defaultValue = "1") int installments,
            @RequestParam(required = false) UUID creditCardId) {
        return ResponseEntity.ok(reports.simulatePurchase(amount, installments, creditCardId));
    }

    @GetMapping("/transaction-details")
    public ResponseEntity<List<TransactionResponseDTO>> getTransactionDetails(@RequestParam Long start, @RequestParam Long end) {
        return ResponseEntity.ok(service.getTransactionDetails(start, end));
    }

    /**
     * Lista despesas gerais pagas agrupadas por categoria no período.
     */
    @GetMapping("/expenses-category")
    public ResponseEntity<List<ChartDataDTO>> getExpensesByCategory(@RequestParam Long start, @RequestParam Long end) {
        return ResponseEntity.ok(service.getExpensesByCategory(start, end));
    }

    /**
     * Lista despesas de cartão de crédito agrupadas por categoria no período.
     */
    @GetMapping("/credit-expenses-category")
    public ResponseEntity<List<ChartDataDTO>> getCreditCardExpensesByCategory(@RequestParam Long start, @RequestParam Long end) {
        return ResponseEntity.ok(service.getCreditCardExpensesByCategory(start, end));
    }

    /**
     * Lista receitas pagas agrupadas por categoria no período.
     */
    @GetMapping("/incomes-category")
    public ResponseEntity<List<ChartDataDTO>> getIncomesByCategory(@RequestParam Long start, @RequestParam Long end) {
        return ResponseEntity.ok(service.getIncomesByCategory(start, end));
    }

    /**
     * Lista gastos veiculares agrupados por tipo de combustível.
     */
    @GetMapping("/fuel-comparison")
    public ResponseEntity<List<ChartDataDTO>> getFuelComparison(@RequestParam Long start, @RequestParam Long end) {
        return ResponseEntity.ok(service.getFuelComparison(start, end));
    }

    /**
     * Lista evolução das despesas do período, opcionalmente filtrada por categoria.
     */
    @GetMapping("/evolution")
    public ResponseEntity<List<ChartDataDTO>> getEvolution(
            @RequestParam Long start,
            @RequestParam Long end,
            @RequestParam(required = false) UUID categoryId) {
        return ResponseEntity.ok(service.getEvolution(start, end, categoryId));
    }

    /**
     * Retorna totais simples de receitas, despesas e saldo do período.
     */
    @GetMapping("/summary")
    public ResponseEntity<FinancialSummaryDTO> getSummary(@RequestParam Long start, @RequestParam Long end) {
        return ResponseEntity.ok(service.getSummary(start, end));
    }

    /**
     * Retorna visão consolidada com saldos, alertas de vencimento e projeções.
     */
    @GetMapping("/full-summary")
    public ResponseEntity<DashboardFullSummaryDTO> getFullSummary(@RequestParam Long start, @RequestParam Long end) {
        return ResponseEntity.ok(service.getFullSummary(start, end));
    }
}
