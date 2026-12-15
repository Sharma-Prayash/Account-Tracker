package com.kshitij.accounttracker.data;

import com.kshitij.accounttracker.data.entity.Category;
import com.kshitij.accounttracker.domain.TxType;
import com.kshitij.accounttracker.ui.Palette;

/** Default categories, tuned for spending in India. Runs once when the category table is empty. */
public final class Seeder {
    private Seeder() {}

    public static void seedIfEmpty(AppDao dao) {
        if (dao.categoryCount() > 0) return;
        int order = 0;
        order = group(dao, order, "Food & Drinks", "🍔", Palette.RED,
                "Groceries|🛒", "Restaurants|🍽️", "Tea & Snacks|☕", "Food delivery|🛵");
        order = group(dao, order, "Housing", "🏠", Palette.INDIGO,
                "Rent|🔑", "Maintenance|🧰", "Electricity|💡", "Water|🚰", "Cooking gas|🔥");
        order = group(dao, order, "Bills & Recharges", "🧾", Palette.GREEN,
                "Mobile|📱", "Internet|🌐", "DTH|📡");
        order = group(dao, order, "Transport", "🚗", Palette.PURPLE,
                "Fuel|⛽", "Cab & Auto|🚕", "Metro & Bus|🚇", "Vehicle service|🔧", "Parking & Tolls|🅿️");
        order = group(dao, order, "Shopping", "🛍️", Palette.PINK,
                "Clothes|👕", "Electronics|💻", "Home items|🛋️");
        order = group(dao, order, "Subscriptions", "📺", Palette.ORANGE,
                "OTT|🎬", "Music|🎵", "Cloud & Apps|☁️");
        order = group(dao, order, "Health", "💊", Palette.TEAL,
                "Doctor|🩺", "Medicines|💊", "Fitness|🏋️");
        order = group(dao, order, "Education", "🎓", Palette.BLUE,
                "Courses|🧑‍🏫", "Books|📚", "Fees|🏫");
        order = group(dao, order, "Entertainment", "🎉", Palette.YELLOW,
                "Movies|🍿", "Games|🎮", "Outings|🎳");
        order = group(dao, order, "Travel", "✈️", Palette.CYAN,
                "Flights|🛫", "Trains|🚆", "Hotels|🏨");
        order = group(dao, order, "Personal care", "💇", Palette.LIME);
        order = group(dao, order, "Family & Gifts", "🎁", Palette.PINK);
        order = group(dao, order, "EMI & Loans", "🏦", Palette.SLATE);
        order = group(dao, order, "Insurance", "☂️", Palette.BLUE);
        order = group(dao, order, "Taxes & Fees", "🧮", Palette.SLATE);
        group(dao, order, "Other", "📦", Palette.SLATE);

        income(dao, 0, "Salary", "💼", Palette.GREEN, true);
        income(dao, 1, "Freelance", "🧑‍💻", Palette.BLUE, false);
        income(dao, 2, "Interest & Dividends", "💰", Palette.TEAL, false);
        income(dao, 3, "Refunds & Cashback", "↩️", Palette.ORANGE, false);
        income(dao, 4, "Gifts received", "🎁", Palette.PINK, false);
        income(dao, 5, "Other income", "💵", Palette.SLATE, false);
    }

    private static int group(AppDao dao, int order, String name, String emoji, int color, String... subs) {
        Category parent = new Category();
        parent.name = name;
        parent.kind = TxType.EXPENSE;
        parent.emoji = emoji;
        parent.color = color;
        parent.sortOrder = order;
        long id = dao.insert(parent);
        int sub = 0;
        for (String s : subs) {
            String[] parts = s.split("\\|");
            Category c = new Category();
            c.name = parts[0];
            c.emoji = parts.length > 1 ? parts[1] : emoji;
            c.kind = TxType.EXPENSE;
            c.parentId = id;
            c.color = color;
            c.sortOrder = sub++;
            dao.insert(c);
        }
        return order + 1;
    }

    private static void income(AppDao dao, int order, String name, String emoji, int color, boolean salary) {
        Category c = new Category();
        c.name = name;
        c.kind = TxType.INCOME;
        c.emoji = emoji;
        c.color = color;
        c.isSalary = salary;
        c.sortOrder = order;
        dao.insert(c);
    }
}
