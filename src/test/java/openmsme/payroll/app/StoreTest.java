package openmsme.payroll.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import openmsme.payroll.domain.Book;
import openmsme.payroll.domain.Employee;
import openmsme.payroll.domain.Employer;
import openmsme.payroll.domain.Entry;
import openmsme.payroll.domain.Line;
import openmsme.payroll.domain.Period;

class StoreTest {

    @TempDir
    Path dir;

    private Employee someone() {
        return new Employee("", "Maria Santos", "EMP-1", "Baker", 2_000_000L, 0,
                "34-1234567-8", "12-345678901-2", "1234-5678-9012", "123-456-789-000", true);
    }

    @Test
    void startsEmptyAndWritesNothingUntilTheFirstChange() throws IOException {
        Path file = dir.resolve("data.json");
        Store store = Store.open(file);
        assertFalse(Files.exists(file));
        assertEquals(0, store.read((Book b) -> b.employees().size()).intValue());

        store.update(book -> book.add(someone()));
        assertTrue(Files.exists(file));
    }

    @Test
    void readsEverythingBackAfterARestart() throws IOException {
        Path file = dir.resolve("data.json");
        Store store = Store.open(file);
        Period p = Period.of(2026, 3, 2);
        store.update(book -> {
            book.setEmployer(new Employer("Sampaguita Bakeshop", "Cebu City", "123", "s", "p", "h"));
            book.add(someone());
            book.run(p).put(new Entry("E1", new BigDecimal("0.50"),
                    List.of(Line.earning("Overtime", 150_000, true)),
                    List.of(Line.deduction("SSS salary loan", 120_000)), 500_000L, "note"));
            book.run(p).setPayDate(LocalDate.parse("2026-03-31"));
        });

        Book reloaded = Store.open(file).read(b -> b);
        assertEquals("Sampaguita Bakeshop", reloaded.employer().name());
        assertEquals(1, reloaded.employees().size());
        assertEquals(2_000_000L, reloaded.employee("E1").monthlyBasicSalary());
        Entry entry = reloaded.run(p).entry("E1");
        assertEquals("0.50", entry.absentDays().toPlainString());
        assertEquals(150_000L, entry.taxableEarnings());
        assertEquals(120_000L, entry.otherDeductions());
        assertEquals(500_000L, entry.benefits());
        assertEquals(LocalDate.parse("2026-03-31"), reloaded.run(p).payDate());
        assertEquals(2, reloaded.nextId());
    }

    @Test
    void rollsBackMemoryWhenAChangeIsRefused() throws IOException {
        Store store = Store.open(dir.resolve("data.json"));
        store.update(book -> book.add(someone()));

        assertThrows(IllegalArgumentException.class,
                () -> store.update(book -> {
                    book.add(someone());
                    throw new IllegalArgumentException("no");
                }));
        assertEquals(1, store.read((Book b) -> b.employees().size()).intValue(), "the half-done change is undone");
    }

    @Test
    void refusesToStartOnADataFileItCannotRead() throws IOException {
        Path file = dir.resolve("data.json");
        Files.writeString(file, "{ not json", StandardCharsets.UTF_8);
        IOException e = assertThrows(IOException.class, () -> Store.open(file));
        assertTrue(e.getMessage().contains("could not be read"));
    }
}
