package com.example.rental.pricing;

import java.nio.channels.UnresolvedAddressException;
import java.util.concurrent.CancellationException;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class PricingClient {

    private final RestClient restClient;

    public PricingClient(RestClient pricingRestClient) {
        this.restClient = pricingRestClient;
    }

    public Quote createQuote(String category, int days) {
        Quote quote;
        try {
            quote = restClient.post()
                    .uri("/quotes")
                    .body(new QuoteRequest(category, days))
                    .retrieve()
                    .body(Quote.class);
        } catch (RestClientException | CancellationException | UnresolvedAddressException error) {
            // The JDK client reports a read timeout as CancellationException and an
            // unknown host (container stopped) as UnresolvedAddressException: both
            // mean "no quote available", never a client error.
            throw new PricingServiceUnavailableException(
                    "Pricing service is unavailable", error);
        }
        if (quote == null) {
            throw new PricingServiceUnavailableException(
                    "Pricing service returned an empty response", null);
        }
        return quote;
    }
}
