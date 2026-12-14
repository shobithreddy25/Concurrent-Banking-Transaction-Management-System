package bank.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record Order(
    @NotNull @Pattern(regexp = "DEPOSIT|WITHDRAW|TRANSFER") String kind,
    @NotNull @Pattern(regexp = "[0-9]{12}") String account,
    @Pattern(regexp = "[0-9]{12}") String target,
    @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount) {}
