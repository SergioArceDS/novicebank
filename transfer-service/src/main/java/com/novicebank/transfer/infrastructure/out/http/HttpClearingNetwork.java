package com.novicebank.transfer.infrastructure.out.http;

import com.novicebank.transfer.application.port.out.ClearingNetwork;
import com.novicebank.transfer.application.port.out.NetworkAnswer;
import com.novicebank.transfer.application.port.out.PaymentOrder;
import com.novicebank.transfer.domain.transfer.TransferId;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.function.Supplier;

@Component
class HttpClearingNetwork implements ClearingNetwork {

    static final String BENEFICIARY_ACCOUNT_NOT_FOUND = "BENEFICIARY_ACCOUNT_NOT_FOUND";
    static final String BENEFICIARY_BANK_REJECTED = "BENEFICIARY_BANK_REJECTED";

    private static final Logger log = LoggerFactory.getLogger(HttpClearingNetwork.class);
    private static final String NETWORK_ACCOUNT_NOT_FOUND = "ACCOUNT_NOT_FOUND";

    private final ClearingNetworkClient client;

    HttpClearingNetwork(ClearingNetworkClient client) {
        this.client = client;
    }

    @Override
    public NetworkAnswer submit(PaymentOrder order) {
        return call(() -> client.submit(NetworkPaymentRequest.from(order)), order.reference());
    }

    @Override
    public NetworkAnswer query(TransferId reference) {
        return call(() -> client.query(reference.value()), reference);
    }

    private NetworkAnswer call(Supplier<@Nullable NetworkPaymentResponse> request, TransferId reference) {
        try {
            return interpret(request.get(), reference);
        } catch (HttpClientErrorException.NotFound e) {
            return new NetworkAnswer.NotFound();
        } catch (CallNotPermittedException e) {
            return new NetworkAnswer.NotProcessed("the clearing network circuit is open");
        } catch (BulkheadFullException e) {
            return new NetworkAnswer.NotProcessed("too many calls to the clearing network in progress");
        } catch (HttpServerErrorException e) {
            return new NetworkAnswer.NotProcessed("the network answered " + e.getStatusCode().value());
        } catch (RestClientResponseException e) {
            log.warn("The clearing network answered {} for transfer {}", e.getStatusCode().value(),
                    reference.value());
            return new NetworkAnswer.NoAnswer("the network answered " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            return ClearingNetworkResilienceConfig.isConnectionFailure(e)
                    ? new NetworkAnswer.NotProcessed("the network could not be reached")
                    : new NetworkAnswer.NoAnswer("no response ("
                            + e.getMostSpecificCause().getClass().getSimpleName() + ")");
        } catch (RestClientException e) {
            return new NetworkAnswer.NoAnswer(e.getClass().getSimpleName());
        }
    }

    private static NetworkAnswer interpret(@Nullable NetworkPaymentResponse response, TransferId reference) {
        if (response == null || response.status() == null) {
            return new NetworkAnswer.NoAnswer("an empty response");
        }
        if (!reference.value().toString().equals(response.reference())) {
            return new NetworkAnswer.NoAnswer("a response for another reference");
        }
        return switch (response.status()) {
            case "ACCEPTED" -> new NetworkAnswer.Accepted();
            case "REJECTED" -> rejected(response.reason());
            case "PROCESSING" -> new NetworkAnswer.Processing();
            default -> new NetworkAnswer.NoAnswer("an unexpected status");
        };
    }

    private static NetworkAnswer rejected(@Nullable String networkReason) {
        String reason = networkReason == null ? "UNSPECIFIED" : networkReason;
        return new NetworkAnswer.Rejected(NETWORK_ACCOUNT_NOT_FOUND.equals(reason) ? BENEFICIARY_ACCOUNT_NOT_FOUND
                : BENEFICIARY_BANK_REJECTED, reason);
    }
}
