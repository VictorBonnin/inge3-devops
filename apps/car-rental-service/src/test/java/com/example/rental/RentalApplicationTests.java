package com.example.rental;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Loads the complete context without MongoDB or a broker: background work
 * and startup database access are disabled, and clients connect lazily.
 */
@SpringBootTest(properties = {
	"app.scheduling.enabled=false",
	"app.mongo.ensure-indexes=false",
	"app.reconcile-on-startup=false",
	"events.transport=none"
})
class RentalApplicationTests {

	@Test
	void contextLoads() {
	}

}
