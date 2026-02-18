package com.example.orderprocessor.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.orderprocessor.config.RabbitMQConfig;
import com.example.orderprocessor.model.OrderEntity;
import com.example.orderprocessor.model.OrderPlacedEvent;
import com.example.orderprocessor.model.OrderProcessedEvent;
import com.example.orderprocessor.model.OrderStatus;
import com.example.orderprocessor.repository.OrderRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OrderFlowIntegrationTest {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("orderdb")
            .withUsername("user")
            .withPassword("password");

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management");

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        if (!MYSQL.isRunning()) {
            MYSQL.start();
        }
        if (!RABBIT.isRunning()) {
            RABBIT.start();
        }
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", () -> RABBIT.getMappedPort(5672));
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private ConnectionFactory connectionFactory;

    private static final String PROCESSED_TEST_QUEUE = "order.processed.test.queue";

    @BeforeEach
    void setupBindings() {
        Queue queue = new Queue(PROCESSED_TEST_QUEUE, false, true, true);
        rabbitAdmin.declareQueue(queue);
        rabbitAdmin.declareBinding(BindingBuilder.bind(queue)
                .to(new org.springframework.amqp.core.TopicExchange(RabbitMQConfig.ORDER_EVENTS_EXCHANGE))
                .with(RabbitMQConfig.ORDER_PROCESSED_ROUTING_KEY));
    }

    @Test
    void shouldConsumeOrderPlacedUpdateDbAndPublishProcessedEvent() {
        String orderId = "it-order-" + UUID.randomUUID();
        OrderPlacedEvent event = new OrderPlacedEvent(orderId, "prod-it", 3, "cust-it", Instant.now());

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.ORDER_EVENTS_EXCHANGE,
                RabbitMQConfig.ORDER_PLACED_ROUTING_KEY,
                event
        );

        Awaitility.await()
                .atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> {
                    Optional<OrderEntity> order = orderRepository.findById(orderId);
                    assertThat(order).isPresent();
                    assertThat(order.get().getStatus()).isEqualTo(OrderStatus.PROCESSED);
                });

        Awaitility.await()
                .atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> {
                    Object raw = rabbitTemplate.receiveAndConvert(PROCESSED_TEST_QUEUE);
                    assertThat(raw).isNotNull();
                    if (raw instanceof Map<?, ?> map) {
                        assertThat(map.get("orderId")).isEqualTo(orderId);
                        assertThat(map.get("status")).isEqualTo("PROCESSED");
                    } else if (raw instanceof OrderProcessedEvent processedEvent) {
                        assertThat(processedEvent.orderId()).isEqualTo(orderId);
                        assertThat(processedEvent.status()).isEqualTo("PROCESSED");
                    }
                });
    }
}
