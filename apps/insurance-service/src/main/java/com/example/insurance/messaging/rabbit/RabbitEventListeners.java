package com.example.insurance.messaging.rabbit;

import java.io.IOException;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.example.insurance.insurance.RentalConfirmedHandler;
import com.example.insurance.query.RentalViewProjector;
import com.rabbitmq.client.Channel;

/** Two independent subscriptions, each with its own durable queue. */
@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "rabbitmq")
public class RabbitEventListeners {

    private final RabbitDeliveryHandler delivery;
    private final RabbitQueues queues;
    private final RentalConfirmedHandler insuranceHandler;
    private final RentalViewProjector projector;

    public RabbitEventListeners(
            RabbitDeliveryHandler delivery,
            RabbitQueues queues,
            RentalConfirmedHandler insuranceHandler,
            RentalViewProjector projector) {
        this.delivery = delivery;
        this.queues = queues;
        this.insuranceHandler = insuranceHandler;
        this.projector = projector;
    }

    @RabbitListener(id = "insurance", queues = "${events.rabbitmq.queues.insurance}", ackMode = "MANUAL",
            autoStartup = "${events.consumer.enabled:true}")
    public void onRentalEvent(Message message, Channel channel) throws IOException {
        delivery.handle(message, channel, queues.queueOf("insurance"), insuranceHandler);
    }

    @RabbitListener(id = "rental-query", queues = "${events.rabbitmq.queues.rental-query}", ackMode = "MANUAL",
            autoStartup = "${events.consumer.enabled:true}")
    public void onProjectionEvent(Message message, Channel channel) throws IOException {
        delivery.handle(message, channel, queues.queueOf("rental-query"), projector);
    }
}
