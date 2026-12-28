package app.analytics.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One bar of the trend chart: what came in and what went out that week. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeeklyTotal {

    /** The Monday the week starts on. */
    private LocalDate start;

    private BigDecimal moneyIn;

    private BigDecimal moneyOut;
}
