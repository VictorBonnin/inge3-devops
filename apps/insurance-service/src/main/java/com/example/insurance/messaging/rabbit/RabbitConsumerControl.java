package com.example.insurance.messaging.rabbit;

import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.example.insurance.messaging.ConsumerControl;

@Component
@ConditionalOnProperty(name = "events.transport", havingValue = "rabbitmq")
public class RabbitConsumerControl implements ConsumerControl {

    private final RabbitListenerEndpointRegistry registry;

    public RabbitConsumerControl(RabbitListenerEndpointRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void pause(String consumer) {
        var container = registry.getListenerContainer(consumer);
        if (container != null) {
            container.stop();
        }
    }

    @Override
    public void resume(String consumer) {
        var container = registry.getListenerContainer(consumer);
        if (container != null) {
            container.start();
        }
    }
}
