package com.cainanbt.softwares.controleja.services.salary;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/** Tabelas oficiais por ano, em resources/tax/tables.json. Atualizar o arquivo nao exige app novo. */
@Component
public class TaxTables {

    public record Bracket(BigDecimal upTo, BigDecimal rate, BigDecimal deduct) {
    }

    public record Reduction(BigDecimal fullUpTo, BigDecimal full, BigDecimal partialUpTo, BigDecimal base,
                            BigDecimal factor) {
    }

    public record Table(int year, List<Bracket> inss, List<Bracket> irrf, BigDecimal dependent,
                        BigDecimal simplified, Reduction reduction) {
    }

    /** Limite de rendimentos tributaveis que obriga a declarar, e o ano em que foram recebidos. */
    public record Filing(int year, BigDecimal limit) {
    }

    private record Content(List<Table> tables, Filing filing, List<String> sources) {
    }

    private final Content content;

    public TaxTables() {
        try (InputStream input = new ClassPathResource("tax/tables.json").getInputStream()) {
            content = JsonMapper.builder().build().readValue(input, Content.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A tabela do ano pedido ou, se ainda nao publicada no app, a mais recente anterior. */
    public Table forYear(int year) {
        return content.tables().stream()
                .filter(table -> table.year() <= year)
                .max(Comparator.comparingInt(Table::year))
                .orElse(content.tables().get(0));
    }

    public Filing filing() {
        return content.filing();
    }
}
