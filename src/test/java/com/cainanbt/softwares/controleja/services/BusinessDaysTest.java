package com.cainanbt.softwares.controleja.services;

import com.cainanbt.softwares.controleja.services.salary.BusinessDays;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BusinessDaysTest {

    @Test
    void countsSaturdayButSkipsSundayAndHolidays() {
        // Maio de 2026: dia 1 e feriado, 2 e sabado, 3 e domingo.
        assertEquals(LocalDate.of(2026, 5, 7), BusinessDays.nthBusinessDay(YearMonth.of(2026, 5), 5));
        // Setembro de 2026: o 5o dia util e sabado 5, sem banco: antecipa para sexta.
        assertEquals(LocalDate.of(2026, 9, 4), BusinessDays.nthBusinessDay(YearMonth.of(2026, 9), 5));
        // Agosto de 2026 comeca no sabado.
        assertEquals(LocalDate.of(2026, 8, 6), BusinessDays.nthBusinessDay(YearMonth.of(2026, 8), 5));
    }

    @Test
    void fixedDayMovesBackToABankingDay() {
        assertEquals(LocalDate.of(2026, 2, 27), BusinessDays.fixedDay(YearMonth.of(2026, 2), 31));
        assertEquals(LocalDate.of(2026, 11, 19), BusinessDays.fixedDay(YearMonth.of(2026, 11), 20));
        // 1o de janeiro cai no mes anterior.
        assertEquals(LocalDate.of(2026, 12, 31), BusinessDays.fixedDay(YearMonth.of(2027, 1), 1));
        assertTrue(BusinessDays.isHoliday(LocalDate.of(2026, 4, 3)));
    }

    @Test
    void invoiceDatesSkipNationalHolidaysForward() {
        var card = new com.cainanbt.softwares.controleja.entities.CreditCard();
        card.setCloseDay(18);
        card.setBestDay(25);
        var dates = new com.cainanbt.softwares.controleja.services.invoices.InvoiceDateService();
        // 25/12/2026 e sexta de Natal: vence na segunda.
        assertEquals(LocalDate.of(2026, 12, 28), dates.calculateExpirationDate(card, 12, 2026));
        assertEquals(LocalDate.of(2026, 12, 18), dates.calculateCloseDate(card, 12, 2026));
    }
}
