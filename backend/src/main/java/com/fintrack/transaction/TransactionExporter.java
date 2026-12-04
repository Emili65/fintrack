package com.fintrack.transaction;

import com.fintrack.category.CategoryType;
import com.fintrack.transaction.dto.TransactionResponse;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Convierte una lista de transacciones en un archivo CSV o Excel (.xlsx). */
@Component
public class TransactionExporter {

    private static final String[] HEADERS = {"Fecha", "Tipo", "Categoría", "Descripción", "Monto"};
    private static final int[] COLUMN_WIDTHS = {12, 10, 22, 40, 16};
    private static final String UTF8_BOM = "\uFEFF";

    // ----- CSV -----

    /**
     * CSV estándar (RFC 4180): separado por comas, UTF-8 con BOM para que Excel muestre bien las tildes.
     * Fechas en ISO (yyyy-MM-dd) y montos con punto decimal, para que el archivo sea fácil de procesar.
     */
    public byte[] toCsv(List<TransactionResponse> transactions) {
        var sb = new StringBuilder(UTF8_BOM);
        appendRow(sb, HEADERS);
        for (TransactionResponse t : transactions) {
            appendRow(sb,
                    t.date().toString(),
                    typeLabel(t.category().type()),
                    t.category().name(),
                    t.description() == null ? "" : t.description(),
                    t.amount().toPlainString());
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void appendRow(StringBuilder sb, String... values) {
        for (int i = 0; i < values.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(csvCell(values[i]));
        }
        sb.append("\r\n");
    }

    static String csvCell(String value) {
        // Evita la "inyección de fórmulas": una celda que empieza con = + - @ se ejecutaría en Excel.
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 && !isNumber(value)) {
            value = "'" + value;
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    private static boolean isNumber(String value) {
        try {
            new BigDecimal(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ----- Excel -----

    /** Hoja con encabezado fijo, filtros, formato de fecha/moneda y totales al final. */
    public byte[] toXlsx(List<TransactionResponse> transactions) {
        try (var workbook = new SXSSFWorkbook(200); var out = new ByteArrayOutputStream()) {
            SXSSFSheet sheet = workbook.createSheet("Movimientos");
            Styles styles = new Styles(workbook);

            Row header = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(styles.header);
                sheet.setColumnWidth(i, COLUMN_WIDTHS[i] * 256);
            }

            BigDecimal income = BigDecimal.ZERO;
            BigDecimal expense = BigDecimal.ZERO;
            int rowIndex = 1;
            for (TransactionResponse t : transactions) {
                Row row = sheet.createRow(rowIndex++);
                Cell date = row.createCell(0);
                date.setCellValue(t.date());
                date.setCellStyle(styles.date);
                row.createCell(1).setCellValue(typeLabel(t.category().type()));
                row.createCell(2).setCellValue(t.category().name());
                row.createCell(3).setCellValue(t.description() == null ? "" : t.description());
                Cell amount = row.createCell(4);
                amount.setCellValue(t.amount().doubleValue());
                amount.setCellStyle(t.category().type() == CategoryType.INCOME ? styles.income : styles.expense);

                if (t.category().type() == CategoryType.INCOME) {
                    income = income.add(t.amount());
                } else {
                    expense = expense.add(t.amount());
                }
            }

            sheet.createFreezePane(0, 1);
            if (!transactions.isEmpty()) {
                sheet.setAutoFilter(new CellRangeAddress(0, rowIndex - 1, 0, HEADERS.length - 1));
            }

            rowIndex++; // fila en blanco antes de los totales
            totalRow(sheet, rowIndex++, "Total ingresos", income, styles);
            totalRow(sheet, rowIndex++, "Total gastos", expense, styles);
            totalRow(sheet, rowIndex, "Balance", income.subtract(expense), styles);

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo generar el archivo Excel", e);
        }
    }

    private static void totalRow(Sheet sheet, int index, String label, BigDecimal value, Styles styles) {
        Row row = sheet.createRow(index);
        Cell labelCell = row.createCell(3);
        labelCell.setCellValue(label);
        labelCell.setCellStyle(styles.totalLabel);
        Cell valueCell = row.createCell(4);
        valueCell.setCellValue(value.doubleValue());
        valueCell.setCellStyle(styles.total);
    }

    private static String typeLabel(CategoryType type) {
        return type == CategoryType.INCOME ? "Ingreso" : "Gasto";
    }

    /** Estilos reutilizados en toda la hoja (Excel tiene un límite de estilos por libro). */
    private static final class Styles {
        final CellStyle header;
        final CellStyle date;
        final CellStyle income;
        final CellStyle expense;
        final CellStyle totalLabel;
        final CellStyle total;

        Styles(Workbook wb) {
            DataFormat fmt = wb.createDataFormat();
            short money = fmt.getFormat("\"$\" #,##0.00");

            Font bold = wb.createFont();
            bold.setBold(true);
            Font white = wb.createFont();
            white.setBold(true);
            white.setColor(IndexedColors.WHITE.getIndex());
            Font green = wb.createFont();
            green.setColor(IndexedColors.GREEN.getIndex());
            Font red = wb.createFont();
            red.setColor(IndexedColors.RED.getIndex());

            header = wb.createCellStyle();
            header.setFont(white);
            header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            date = wb.createCellStyle();
            date.setDataFormat(fmt.getFormat("dd/mm/yyyy"));
            date.setAlignment(HorizontalAlignment.LEFT);

            income = wb.createCellStyle();
            income.setDataFormat(money);
            income.setFont(green);

            expense = wb.createCellStyle();
            expense.setDataFormat(money);
            expense.setFont(red);

            totalLabel = wb.createCellStyle();
            totalLabel.setFont(bold);
            totalLabel.setAlignment(HorizontalAlignment.RIGHT);

            total = wb.createCellStyle();
            total.setDataFormat(money);
            total.setFont(bold);
            total.setBorderTop(BorderStyle.THIN);
        }
    }
}
