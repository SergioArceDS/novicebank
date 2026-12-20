package com.novicebank.load;

import com.novicebank.load.support.DemoCustomers;
import com.novicebank.load.support.GatewayRequests;
import com.novicebank.load.support.LoadSettings;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;

import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.core.CoreDsl.slo;

public class AccountReadsSimulation extends Simulation {

    private final LoadSettings settings = LoadSettings.forSimulation(
            new LoadSettings.SimulationDefaults(20, 300));
    private final DemoCustomers customers = DemoCustomers.prepare(settings);

    private final ScenarioBuilder reads = scenario("Account reads")
            .feed(customers.accountReads())
            .exec(GatewayRequests.readAccount(customers.tokens()));

    {
        setUp(reads.injectOpen(settings.openInjection()))
                .protocols(GatewayRequests.protocol(settings))
                .slos(
                        slo.requests().responseTime().percentile(95).lt(settings.p95Millis()),
                        slo.requests().errorRatio().lt(settings.maxFailedPercent()));
    }

    @Override
    public void after() {
        customers.close();
    }
}
