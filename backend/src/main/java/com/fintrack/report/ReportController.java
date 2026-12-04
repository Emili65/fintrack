package com.fintrack.report;

import com.fintrack.category.CategoryType;
import com.fintrack.report.dto.CategoryBreakdown;
import com.fintrack.report.dto.MonthlyPoint;
import com.fintrack.report.dto.SummaryResponse;
import com.fintrack.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

@RestController
@RequestMapping("/api/reports")
@Tag(name = "Reportes")
public class ReportController {

    private final ReportService reportService;
    private final ReportExportService reportExportService;

    public ReportController(ReportService reportService, ReportExportService reportExportService) {
        this.reportService = reportService;
        this.reportExportService = reportExportService;
    }

    @GetMapping("/summary")
    @Operation(summary = "Totales de ingresos, gastos, balance y tasa de ahorro (por defecto, el mes actual)")
    public SummaryResponse summary(
            @AuthenticationPrincipal AuthUser user,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        YearMonth current = YearMonth.now();
        return reportService.summary(user.id(),
                from != null ? from : current.atDay(1),
                to != null ? to : current.atEndOfMonth());
    }

    @GetMapping("/by-category")
    @Operation(summary = "Distribución por categoría para un tipo (por defecto gastos del mes actual)")
    public List<CategoryBreakdown> byCategory(
            @AuthenticationPrincipal AuthUser user,
            @RequestParam(defaultValue = "EXPENSE") CategoryType type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        YearMonth current = YearMonth.now();
        return reportService.byCategory(user.id(), type,
                from != null ? from : current.atDay(1),
                to != null ? to : current.atEndOfMonth());
    }

    @GetMapping("/monthly")
    @Operation(summary = "Ingresos y gastos de los 12 meses de un año")
    public List<MonthlyPoint> monthly(@AuthenticationPrincipal AuthUser user,
                                      @RequestParam @Min(2000) @Max(2100) int year) {
        return reportService.monthly(user.id(), year);
    }

    /**
     * Descarga un reporte completo (resumen + por categoría + mensual) en CSV o XLSX.
     *
     * <p>Parámetros opcionales {@code from}/{@code to} delimitan el periodo del resumen y el
     * desglose por categoría; {@code year} controla los datos del gráfico mensual (por defecto
     * el año actual). Si se omiten {@code from}/{@code to} se usa el mes en curso.</p>
     */
    @GetMapping("/export")
    @Operation(summary = "Descarga el reporte completo en CSV o XLSX")
    public ResponseEntity<byte[]> export(
            @AuthenticationPrincipal AuthUser user,
            @RequestParam(defaultValue = "xlsx") String format,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Integer year) throws IOException {

        YearMonth current = YearMonth.now();
        LocalDate resolvedFrom = from != null ? from : current.atDay(1);
        LocalDate resolvedTo   = to   != null ? to   : current.atEndOfMonth();
        int resolvedYear = year != null ? year : current.getYear();

        SummaryResponse summary = reportService.summary(user.id(), resolvedFrom, resolvedTo);
        List<CategoryBreakdown> breakdown = reportService.byCategory(
                user.id(), CategoryType.EXPENSE, resolvedFrom, resolvedTo);
        List<MonthlyPoint> monthly = reportService.monthly(user.id(), resolvedYear);

        byte[] body;
        String contentType;
        String filename;

        if ("csv".equalsIgnoreCase(format)) {
            // Para CSV devolvemos solo el resumen; el desglose y el mensual
            // se incluyen concatenados, separados por una línea en blanco.
            byte[] summaryBytes  = reportExportService.summaryAsCsv(summary);
            byte[] categoryBytes = reportExportService.byCategoryAsCsv(breakdown, resolvedFrom, resolvedTo);
            byte[] monthlyBytes  = reportExportService.monthlyAsCsv(monthly, resolvedYear);

            body = concat(summaryBytes, "\n".getBytes(), categoryBytes, "\n".getBytes(), monthlyBytes);
            contentType = "text/csv;charset=UTF-8";
            filename = "fintrack-reporte-" + resolvedFrom + ".csv";
        } else {
            body = reportExportService.fullReportAsXlsx(summary, breakdown, monthly);
            contentType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            filename = "fintrack-reporte-" + resolvedFrom + ".xlsx";
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(filename).build());
        headers.setContentLength(body.length);

        return ResponseEntity.ok().headers(headers).body(body);
    }

    private static byte[] concat(byte[]... arrays) {
        int total = 0;
        for (byte[] a : arrays) total += a.length;
        byte[] result = new byte[total];
        int pos = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, result, pos, a.length);
            pos += a.length;
        }
        return result;
    }
}
