package com.kshitij.accounttracker.data;

import static org.junit.Assert.assertEquals;

import com.kshitij.accounttracker.data.entity.RecurringRule;
import com.kshitij.accounttracker.domain.Freq;

import org.junit.Test;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

/** R7: reminder days follow the same rules as posting (payments left, end date, overdue first). */
public class ReminderDaysTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-12-15");

    private static RecurringRule weekly(String next, Integer remaining) {
        RecurringRule r = new RecurringRule();
        r.freq = Freq.WEEKLY;
        r.nextDue = LocalDate.parse(next);
        r.startDate = r.nextDue;
        r.remaining = remaining;
        r.active = true;
        return r;
    }

    private static List<LocalDate> days(RecurringRule r) {
        return MaintenanceRunner.upcomingDays(Collections.singletonList(r), TODAY);
    }

    @Test
    public void onePaymentLeftGivesOneDay() {
        assertEquals(Collections.singletonList(LocalDate.parse("2026-12-16")), days(weekly("2026-12-16", 1)));
    }

    @Test
    public void zeroLeftGivesNone() {
        assertEquals(0, days(weekly("2026-12-16", 0)).size());
    }

    @Test
    public void overdueOccurrenceUsesUpAPayment() {
        // Due on the 10th (overdue) and the 17th; only 2 left: the overdue one counts, so only the 17th remains.
        assertEquals(Collections.singletonList(LocalDate.parse("2026-12-17")), days(weekly("2026-12-10", 2)));
    }

    @Test
    public void endDateStopsReminders() {
        RecurringRule r = weekly("2026-12-16", null);
        r.endDate = LocalDate.parse("2026-12-24");
        assertEquals(2, days(r).size()); // 16th and 23rd
    }
}
