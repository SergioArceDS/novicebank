package com.novicebank.load;

import com.novicebank.load.support.DemoCustomers;
import com.novicebank.load.support.GatewayRequests;
import com.novicebank.load.support.LoadSettings;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;

import java.util.List;

import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.core.CoreDsl.slo;

public class InternalTransfersSimulation extends Simulation {

    private static final List<String> SETTLED = List.of("COMPLETED", "REJECTED");
    private static final List<String> EXPECTED = List.of("COMPLETED");

    private final LoadSettings settings = LoadSettings.forSimulation(
            new LoadSettings.SimulationDefaults(10, 500));
    private final DemoCustomers customers = DemoCustomers.prepare(settings);

    private final ScenarioBuilder transfers = scenario("Internal transfer")
            .feed(customers.internalTransfers())
            .exec(GatewayRequests.createInternalTransfer(customers.tokens()))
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
