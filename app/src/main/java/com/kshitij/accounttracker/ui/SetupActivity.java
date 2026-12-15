package com.kshitij.accounttracker.ui;

import android.content.Context;
import android.content.Intent;

import androidx.biometric.BiometricManager;

import com.kshitij.accounttracker.data.MaintenanceRunner;
import com.kshitij.accounttracker.data.Repository;
import com.kshitij.accounttracker.data.Settings;
import com.kshitij.accounttracker.data.Snapshot;
import com.kshitij.accounttracker.data.entity.FinanceConfig;

/** First-run setup: salary day, rollover rule, currency, biometrics. */
public class SetupActivity extends ScrollActivity {
    private int day = 1;

    @Override
    protected String screenTitle() {
        return "Welcome";
    }

    @Override
    protected boolean renderOnce() {
        return true;
    }

    @Override
    protected void render(Snapshot s) {
        Settings st = Settings.of(this);
        FinanceConfig cfg = s.config;
        day = cfg.cycleStartDay;
        Cards.Card intro = Cards.add(content, "Let's set up your salary cycle", null, null);
        Cards.note(intro.body, "Your spending is tracked from one salary day to the next, separately from savings "
                + "and investments, even when they all sit in the same bank account.");

        Form f = new Form(this, content);
        f.section("Salary cycle");
        Form.Field dayField = f.picker("My salary usually arrives on", null);
        dayField.set(Ui.ordinal(day) + " of every month");
        dayField.edit.setOnClickListener(v -> pickDay(dayField));
        f.help("A cycle runs from this day to the day before it next month. Pick 1st if you'd rather track calendar months.");
        Form.Switch early = f.toggleSwitch("Start the cycle on the day salary actually arrives",
                "If it's credited up to 6 days early or late, the new cycle starts that day.");
        early.set(cfg.salaryDriven);

        Form.Toggle roll = f.toggle("Money left unspent at the end of a cycle", "Move to Savings", "Carry forward");
        roll.select(cfg.sweeps() ? 0 : 1);

        f.section("Display");
        Form.Field currency = f.text("Currency symbol");
        currency.set(cfg.currency);

        Form.Switch bio = null;
        if (BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                == BiometricManager.BIOMETRIC_SUCCESS) {
            f.section("Security");
            bio = f.toggleSwitch("Unlock with fingerprint / face", "Your PIN still works as a fallback.");
            bio.set(true);
        }
        final Form.Switch bioF = bio;

        Context app = getApplicationContext();
        f.button("Continue", true, v -> {
            String cur = currency.text();
            if (cur.isEmpty() || cur.length() > 4) {
                currency.error("1–4 characters, e.g. ₹");
                return;
            }
            boolean salaryDriven = early.on();
            String rollover = roll.selected() == 1 ? FinanceConfig.ROLLOVER_CARRY : FinanceConfig.ROLLOVER_SAVINGS;
            int chosenDay = day;
            if (bioF != null) st.setBiometric(bioF.on());
            Bg.run(this, () -> {
                Repository repo = Repository.of(app);
                repo.setCycleSettings(chosenDay, salaryDriven, rollover);
                repo.setCurrency(cur);
                MaintenanceRunner.run(app);
                return true;
            }, ok -> {
                st.setSetupDone(true);
                startActivity(new Intent(this, MainActivity.class));
                finish();
            }, e -> Ui.info(this, "Couldn't save", String.valueOf(e.getMessage())));
        });
    }

    private void pickDay(Form.Field field) {
        CharSequence[] items = new CharSequence[28];
        for (int i = 0; i < 28; i++) items[i] = Ui.ordinal(i + 1);
        Ui.pick(this, "Salary day", items, which -> {
            day = which + 1;
            field.set(Ui.ordinal(day) + " of every month");
        });
    }
}
