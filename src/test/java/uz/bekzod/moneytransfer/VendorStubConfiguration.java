package uz.bekzod.moneytransfer;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

@TestConfiguration(proxyBeanMethods = false)
class VendorStubConfiguration {

    @Bean(initMethod = "start", destroyMethod = "stop")
    WireMockServer vendorStub() {
        return new WireMockServer(wireMockConfig().dynamicPort());
    }

    @Bean
    DynamicPropertyRegistrar vendorUrl(WireMockServer vendorStub) {
        return registry -> registry.add("vendor.base-url", vendorStub::baseUrl);
    }
}
