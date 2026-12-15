package com.kshitij.accounttracker.data;

import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.data.entity.Holding;
import com.kshitij.accounttracker.data.entity.Txn;
import com.kshitij.accounttracker.domain.Money;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

/**
 * Plain CSV of all transactions, for Excel/Sheets/Python. NOT encrypted: the user is warned
 * before export.
 *
 * <p>Text cells starting with {@code = + - @} (or tab/CR) are prefixed with a quote so a
 * spreadsheet never evaluates them as formulas (CSV/formula injection, e.g. a note like
 * {@code =HYPERLINK(...)}).
 */
public final class CsvExporter {
    private CsvExporter() {}

    public static int write(Snapshot s, OutputStream out) throws IOException {
        Writer w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        w.write(0xFEFF); // BOM so Excel opens UTF-8 (₹) correctly
        w.write("Date,Type,Amount,Account,Fund,To account,To fund,Category,Subcategory,Investment,Person,Note\r\n");
        int n = 0;
        for (Txn t : s.txns) {
            Category cat = s.category(t.categoryId);
            Category top = s.topCategory(t.categoryId);
            Holding h = t.holdingId == null ? null : s.holdingById.get(t.holdingId);
            cell(w, t.date.toString(), false);
            cell(w, t.type.label, false);
            cell(w, (t.amount < 0 ? "-" : "") + Money.toInput(t.amount), false);
            cell(w, s.accountName(t.accountId), false);
            cell(w, t.fund.label, false);
            cell(w, t.toAccountId == null ? "" : s.accountName(t.toAccountId), false);
            cell(w, t.toFund == null ? "" : t.toFund.label, false);
            cell(w, top == null ? "" : top.name, false);
            cell(w, (cat != null && cat != top) ? cat.name : "", false);
            cell(w, h == null ? "" : h.name, false);
            cell(w, t.personId == null ? "" : s.personName(t.personId), false);
            cell(w, t.note == null ? "" : t.note, true);
            w.write("\r\n");
            n++;
        }
        w.flush();
        return n;
    }

    private static void cell(Writer w, String v, boolean last) throws IOException {
        String s = v == null ? "" : v;
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 && !s.matches("-?\\d+(\\.\\d+)?")) {
            s = "'" + s;
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        w.write(s);
        if (!last) w.write(',');
    }
}
