package systems.arthais.lottery.domain.vo;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public record TicketCombination(List<Integer> numbers) {
    public static final int REQUIRED_NUMBERS = 6;
    public static final int MIN_NUMBER = 1;
    public static final int MAX_NUMBER = 60;

    public TicketCombination {
        Objects.requireNonNull(numbers, "numbers");
        if (numbers.size() != REQUIRED_NUMBERS) {
            throw new IllegalArgumentException("A ticket must contain exactly six numbers");
        }
        if (numbers.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Ticket numbers must not be null");
        }
        if (new HashSet<>(numbers).size() != REQUIRED_NUMBERS) {
            throw new IllegalArgumentException("Ticket numbers must be distinct");
        }
        if (numbers.stream().anyMatch(number -> number < MIN_NUMBER || number > MAX_NUMBER)) {
            throw new IllegalArgumentException("Ticket numbers must be between 1 and 60");
        }
        numbers = numbers.stream().sorted().toList();
    }

    public int matches(TicketCombination other) {
        Objects.requireNonNull(other, "other");
        int matches = 0;
        for (int number : numbers) {
            if (other.numbers.contains(number)) {
                matches++;
            }
        }
        return matches;
    }

    public String toCanonicalString() {
        return numbers.stream()
                .map(number -> String.format(Locale.ROOT, "%02d", number))
                .reduce((left, right) -> left + "," + right)
                .orElseThrow();
    }
}
