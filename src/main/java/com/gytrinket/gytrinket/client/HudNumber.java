package com.gytrinket.gytrinket.client;

import java.util.Locale;

/** 每个 HUD 数值只保留最近一次格式化结果，插值或区域设置改变时立即刷新。 */
public final class HudNumber {
    private final String pattern;
    private Locale locale;
    private double value;
    private String text;

    public HudNumber(String pattern) {
        this.pattern = pattern;
    }

    public String format(double current) {
        Locale currentLocale = Locale.getDefault(Locale.Category.FORMAT);
        if (locale != currentLocale || Double.compare(value, current) != 0) {
            text = String.format(currentLocale, pattern, current);
            locale = currentLocale;
            value = current;
        }
        return text;
    }
}
