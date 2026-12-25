package uz.bekzod.moneytransfer.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("vendor")
public record VendorProperties(URI baseUrl, Duration connectTimeout, Duration readTimeout) {
}
