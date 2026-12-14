package com.portfolio.wallet;

import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WalletConcurrencyIntegrationTest extends AbstractWalletConcurrencyIntegrationTest {

    @Override
    protected String expectedDatabaseProductName() {
        return "H2";
    }
}
