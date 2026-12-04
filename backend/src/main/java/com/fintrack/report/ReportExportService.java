package com.fintrack.report;

import com.fintrack.category.CategoryType;
import com.fintrack.report.dto.CategoryBreakdown;
import com.fintrack.report.dto.MonthlyPoint;
import com.fintrack.report.dto.SummaryResponse;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * Genera archivos CSV y XLSX con los datos de los tres tipos de reporte:
 * resumen, distribución por categoría y puntos mensuales.
 */
@Service
public class ReportExportService {

    private static final String[] MONTH_NAMES_ES = {
            "Enero","Febrero","Marzo","Abril","Mayo","Junio",
            "Julio","Agosto","Septiembre","Octubre","Noviembre","Diciembre"
    };

    // -------------------------------------------------------------------------
    // CSV
    // -------------------------------------------------------------------------

    public byte[] summaryAsCsv(SummaryResponse s) {
        StringBuilder sb = new StringBuilder();
        sb.append("Campo,Valor\n");
        sb.append("Desde,").append(s.from()).append('\n');
        sb.append("Hasta,").append(s.to()).append('\n');
        sb.append("Total ingresos,").append(s.totalIncome()).append('\n');
        sb.append("Total gastos,").append(s.totalExpense()).append('\n');
        sb.append("Balance,").append(s.balance()).append('\n');
        sb.append("Tasa de ahorro (%),").append(s.savingsRate()).append('\n');
        sb.append("Número de movimientos,").append(s.transactionCount()).append('\n');
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    public byte[] byCategoryAsCsv(List<CategoryBreakdown> breakdown, LocalDate from, LocalDate to) {
        StringBuilder sb = new StringBuilder();
        sb.append("Período: ").append(from).append(" a ").append(to).append('\n');
        sb.append("Categoría,Total,Porcentaje (%)\n");
        for (CategoryBreakdown b : breakdown) {
            sb.append(escapeCsv(b.name())).append(',')
              .append(b.total()).append(',')
              .append(b.percentage()).append('\n');
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    public byte[] monthlyAsCsv(List<MonthlyPoint> points, int year) {
        StringBuilder sb = new StringBuilder();
        sb.append("Año: ").append(year).append('\n');
        sb.append("Mes,Ingresos,Gastos,Balance\n");
        for (MonthlyPoint p : points) {
            sb.append(MONTH_NAMES_ES[p.month() - 1]).append(',')
              .append(p.income()).append(',')
              .append(p.expense()).append(',')
              .append(p.balance()).append('\n');
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    // -------------------------------------------------------------------------
    // XLSX  (tres hojas en un mismo libro)
    // -------------------------------------------------------------------------

    public byte[] fullReportAsXlsx(SummaryResponse summary,
                                   List<CategoryBreakdown> breakdown,
                                   List<MonthlyPoint> monthly) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            CellStyle headerStyle = createHeaderStyle(wb);
            CellStyle currencyStyle = createCurrencyStyle(wb);
            CellStyle percentStyle = createPercentStyle(wb);

            writeSummarySheet(wb, summary, headerStyle, currencyStyle);
            writeByCategorySheet(wb, breakdown, headerStyle, currencyStyle, percentStyle);
            writeMonthlySheet(wb, monthly, headerStyle, currencyStyle);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }

    // ---- Hoja 1: Resumen ----------------------------------------------------

    private void writeSummarySheet(XSSFWorkbook wb, SummaryResponse s,
                                   CellStyle headerStyle, CellStyle currencyStyle) {
        Sheet sheet = wb.createSheet("Resumen");
        sheet.setColumnWidth(0, 30 * 256);
        sheet.setColumnWidth(1, 22 * 256);

        int r = 0;
        writeHeaderRow(sheet, r++, headerStyle, "Campo", "Valor");
        writeRow(sheet, r++, "Desde", s.from().toString());
        writeRow(sheet, r++, "Hasta", s.to().toString());
        writeNumericRow(sheet, r++, currencyStyle, "Total ingresos", s.totalIncome());
        writeNumericRow(sheet, r++, currencyStyle, "Total gastos", s.totalExpense());
        writeNumericRow(sheet, r++, currencyStyle, "Balance", s.balance());
        writeRow(sheet, r++, "Tasa de ahorro (%)", s.savingsRate().toPlainString());
        writeRow(sheet, r, "Número de movimientos", String.valueOf(s.transactionCount()));
    }

    // ---- Hoja 2: Por categoría ----------------------------------------------

    private void writeByCategorySheet(XSSFWorkbook wb, List<CategoryBreakdown> breakdown,
                                      CellStyle headerStyle, CellStyle currencyStyle,
                                      CellStyle percentStyle) {
        Sheet sheet = wb.createSheet("Por categoría");
        sheet.setColumnWidth(0, 28 * 256);
        sheet.setColumnWidth(1, 20 * 256);
        sheet.setColumnWidth(2, 16 * 256);

        int r = 0;
        writeHeaderRow(sheet, r++, headerStyle, "Categoría", "Total", "Porcentaje (%)");
        for (CategoryBreakdown b : breakdown) {
            Row row = sheet.createRow(r++);
            row.createCell(0).setCellValue(b.name());
            Cell totalCell = row.createCell(1);
            totalCell.setCellValue(b.total().doubleValue());
            totalCell.setCellStyle(currencyStyle);
            Cell pctCell = row.createCell(2);
            pctCell.setCellValue(b.percentage().doubleValue());
            pctCell.setCellStyle(percentStyle);
        }

        // Fila de totales
        if (!breakdown.isEmpty()) {
            Row totalRow = sheet.createRow(r);
            totalRow.createCell(0).setCellValue("TOTAL");
            double grandTotal = breakdown.stream()
                    .mapToDouble(b -> b.total().doubleValue()).sum();
            Cell tc = totalRow.createCell(1);
            tc.setCellValue(grandTotal);
            tc.setCellStyle(currencyStyle);
        }
    }

    // ---- Hoja 3: Mensual ----------------------------------------------------

    private void writeMonthlySheet(XSSFWorkbook wb, List<MonthlyPoint> points,
                                   CellStyle headerStyle, CellStyle currencyStyle) {
        Sheet sheet = wb.createSheet("Mensual");
        sheet.setColumnWidth(0, 20 * 256);
        sheet.setColumnWidth(1, 20 * 256);
        sheet.setColumnWidth(2, 20 * 256);
        sheet.setColumnWidth(3, 20 * 256);

        int r = 0;
        writeHeaderRow(sheet, r++, headerStyle, "Mes", "Ingresos", "Gastos", "Balance");
        for (MonthlyPoint p : points) {
            Row row = sheet.createRow(r++);
            row.createCell(0).setCellValue(MONTH_NAMES_ES[p.month() - 1]);
            Cell inc = row.createCell(1);
            inc.setCellValue(p.income().doubleValue());
            inc.setCellStyle(currencyStyle);
            Cell exp = row.createCell(2);
            exp.setCellValue(p.expense().doubleValue());
            exp.setCellStyle(currencyStyle);
            Cell bal = row.createCell(3);
            bal.setCellValue(p.balance().doubleValue());
            bal.setCellStyle(currencyStyle);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void writeHeaderRow(Sheet sheet, int rowNum, CellStyle style, String... headers) {
        Row row = sheet.createRow(rowNum);
        for (int i = 0; i < headers.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(style);
        }
    }

    private void writeRow(Sheet sheet, int rowNum, String label, String value) {
        Row row = sheet.createRow(rowNum);
        row.createCell(0).setCellValue(label);
        row.createCell(1).setCellValue(value);
    }

    private void writeNumericRow(Sheet sheet, int rowNum, CellStyle style, String label, BigDecimal value) {
        Row row = sheet.createRow(rowNum);
        row.createCell(0).setCellValue(label);
        Cell cell = row.createCell(1);
        cell.setCellValue(value.doubleValue());
        cell.setCellStyle(style);
    }

    private CellStyle createHeaderStyle(XSSFWorkbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setBorderBottom(BorderStyle.THIN);
        return style;
    }

    private CellStyle createCurrencyStyle(XSSFWorkbook wb) {
        CellStyle style = wb.createCellStyle();
        DataFormat fmt = wb.createDataFormat();
        style.setDataFormat(fmt.getFormat("#,##0.00"));
        return style;
    }

    private CellStyle createPercentStyle(XSSFWorkbook wb) {
        CellStyle style = wb.createCellStyle();
        DataFormat fmt = wb.createDataFormat();
        style.setDataFormat(fmt.getFormat("0.0"));
        return style;
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
