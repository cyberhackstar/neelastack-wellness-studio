package com.neelastack.wellness;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ClassRequest(
        @Min(1) @Max(7) int day,
        @NotNull @Pattern(regexp = "([01][0-9]|2[0-3]):[0-5][0-9]") String time,
        @NotBlank @Size(max = 80) String name,
        @Min(10) @Max(180) int min,
        @NotBlank @Size(max = 30) String level) {}
