package com.example.insurance;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import com.example.insurance.messaging.DeadLetterAdmin;
import com.example.insurance.messaging.redis.RedisListConsumers;
import com.example.insurance.messaging.rabbit.RabbitEventListeners;
import com.example.insurance.outbox.EventPublisher;

/** The three transports wire without MongoDB or a broker (clients connect lazily). */
class InsuranceApplicationTests {

    @Nested
    @SpringBootTest(properties = {"events.transport=none", "app.scheduling.enabled=false",
        "app.mongo.ensure-indexes=false"})
    class WithoutTransport {
        @Autowired
        ApplicationContext context;

        @Test
        void loads() {
            assertFalse(context.getBeansOfType(DeadLetterAdmin.class).size() > 0);
            assertTrue(context.getBean(EventPublisher.class).transport().equals("none"));
        }
    }

    @Nested
    @SpringBootTest(properties = {"events.transport=rabbitmq", "app.scheduling.enabled=false",
        "app.mongo.ensure-indexes=false", "events.consumer.enabled=false"})
    class WithRabbitMq {
        @Autowired
        ApplicationContext context;

        @Test
        void wiresListenersPublisherAndDeadLetterAdmin() {
            assertTrue(context.getBeansOfType(RabbitEventListeners.class).size() == 1);
            assertTrue(context.getBean(EventPublisher.class).transport().equals("rabbitmq"));
            assertTrue(context.getBean(DeadLetterAdmin.class).transport().equals("rabbitmq"));
        }
    }

    @Nested
    @SpringBootTest(properties = {"events.transport=redis-lists", "app.scheduling.enabled=false",
        "app.mongo.ensure-indexes=false", "events.consumer.enabled=false"})
    class WithRedisLists {
        @Autowired
        ApplicationContext context;

        @Test
        void wiresWorkersAndPublisher() {
            assertTrue(context.getBeansOfType(RedisListConsumers.class).size() == 1);
            assertTrue(context.getBean(EventPublisher.class).transport().equals("redis-lists"));
        }
    }
}
