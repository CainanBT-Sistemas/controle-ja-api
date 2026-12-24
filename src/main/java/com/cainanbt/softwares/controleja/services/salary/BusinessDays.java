package com.cainanbt.softwares.controleja.services.salary;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.MonthDay;
import java.time.YearMonth;
import java.util.Set;

/**
 * Datas de pagamento com os feriados nacionais (Portaria MGI do calendario federal). Carnaval e Corpus
 * Christi sao ponto facultativo e feriados locais nao entram, por isso a data e sempre uma previsao.
 */
public final class BusinessDays {

    private static final Set<MonthDay> FIXED_HOLIDAYS = Set.of(
            MonthDay.of(Month.JANUARY, 1), MonthDay.of(Month.APRIL, 21), MonthDay.of(Month.MAY, 1),
            MonthDay.of(Month.SEPTEMBER, 7), MonthDay.of(Month.OCTOBER, 12), MonthDay.of(Month.NOVEMBER, 2),
            MonthDay.of(Month.NOVEMBER, 15), MonthDay.of(Month.NOVEMBER, 20), MonthDay.of(Month.DECEMBER, 25));

    private BusinessDays() {
    }

    public static boolean isHoliday(LocalDate date) {
        return FIXED_HOLIDAYS.contains(MonthDay.from(date)) || date.equals(easter(date.getYear()).minusDays(2));
    }

    /** Dia fixo do mes (ou o ultimo, se o mes for menor); sem expediente bancario, antecipa. */
    public static LocalDate fixedDay(YearMonth month, int day) {
        return previousBankingDay(month.atDay(Math.min(day, month.lengthOfMonth())));
    }

    /** N-esimo dia util do mes: sabado conta, domingo e feriado nao (IN MTP 2/2021). */
    public static LocalDate nthBusinessDay(YearMonth month, int nth) {
        LocalDate found = month.atDay(1);
        int count = 0;
        for (int day = 1; day <= month.lengthOfMonth() && count < nth; day++) {
            LocalDate date = month.atDay(day);
            if (date.getDayOfWeek() != DayOfWeek.SUNDAY && !isHoliday(date)) {
                found = date;
                count++;
            }
        }
        // O banco nao credita no sabado.
        return previousBankingDay(found);
    }

    private static LocalDate previousBankingDay(LocalDate date) {
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY
                || isHoliday(date)) {
            date = date.minusDays(1);
        }
        return date;
    }

    /** Calculo gregoriano anonimo (Meeus/Jones/Butcher). */
    static LocalDate easter(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }
}
