package com.novicebank.load;

import com.novicebank.load.support.DemoCustomers;
import com.novicebank.load.support.GatewayRequests;
import com.novicebank.load.support.LoadSettings;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;

import java.util.List;

import static io.gatling.javaapi.core.CoreDsl.scenario;

public class InterbankTransfersSimulation extends Simulation {

    private static final List<String> SETTLED = List.of("COMPLETED", "REJECTED", "MANUAL_REVIEW");
    private static final List<String> EXPECTED = List.of("COMPLETED");

    private final LoadSettings settings = LoadSettings.forSimulation(
            new LoadSettings.SimulationDefaults(5, 500));
    private final DemoCustomers customers = DemoCustomers.prepare(settings);

    private final ScenarioBuilder transfers = scenario("Interbank transfer")
            .feed(customers.interbankTransfers())
            .exec(GatewayRequests.createInterbankTransfer(customers.tokens()))
            .exec(GatewayRequests.settle(customers.tokens(), SETTLED, settings.settleTimeout(), EXPECTED));

    {
        setUp(transfers.injectOpen(settings.openInjection()))
                .protocols(GatewayRequests.protocol(settings))
                .slos(GatewayRequests.transferSlos(settings));
    }

    @Override
    public void after() {
        customers.close();
    }
}
