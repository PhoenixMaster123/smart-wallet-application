package app.exchange.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

/** Where the reference rates come from. New ones are out on working days at about 16:00 in Frankfurt. */
@FeignClient(name = "european-central-bank", url = "${exchange.source}")
public interface EuropeanCentralBankClient {

    /** An XML file, see {@link app.exchange.client.dto.DailyRates#read}. */
    @GetMapping("/stats/eurofxref/eurofxref-daily.xml")
    byte[] getDailyRates();

    /** The same for each of the last 90 days. */
    @GetMapping("/stats/eurofxref/eurofxref-hist-90d.xml")
    byte[] getRecentRates();
}
