package com.example.orderprocessor.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.orderprocessor.model.OrderEntity;
import com.example.orderprocessor.model.OrderPlacedEvent;
import com.example.orderprocessor.model.OrderStatus;
import com.example.orderprocessor.repository.OrderRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderProcessingServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private OrderProcessingService orderProcessingService;

    private OrderPlacedEvent event;

    @BeforeEach
    void setUp() {
        event = new OrderPlacedEvent(
                "order-test-1",
                "product-1",
                2,
                "customer-1",
                Instant.now()
        );
    }

    @Test
    void processOrderPlacedEvent_createsAndProcessesNewOrder() {
        when(orderRepository.findById(event.orderId())).thenReturn(Optional.empty());
        List<OrderStatus> savedStatuses = new ArrayList<>();
        when(orderRepository.save(org.mockito.ArgumentMatchers.any(OrderEntity.class)))
                .thenAnswer(invocation -> {
                    OrderEntity order = invocation.getArgument(0);
                    savedStatuses.add(order.getStatus());
                    return order;
                });

        boolean result = orderProcessingService.processOrderPlacedEvent(event);

        assertThat(result).isTrue();
        verify(orderRepository, times(2)).save(argThat(order ->
            order.getId().equals(event.orderId())));
        assertThat(savedStatuses).containsExactly(OrderStatus.PROCESSING, OrderStatus.PROCESSED);
    }

    @Test
    void processOrderPlacedEvent_isIdempotentWhenAlreadyProcessed() {
        OrderEntity existing = new OrderEntity();
        existing.setId(event.orderId());
        existing.setStatus(OrderStatus.PROCESSED);

        when(orderRepository.findById(event.orderId())).thenReturn(Optional.of(existing));

        boolean result = orderProcessingService.processOrderPlacedEvent(event);

        assertThat(result).isFalse();
    }

    @Test
    void updateOrderStatus_updatesExistingOrder() {
        OrderEntity existing = new OrderEntity();
        existing.setId(event.orderId());
        existing.setStatus(OrderStatus.PENDING);

        when(orderRepository.findById(event.orderId())).thenReturn(Optional.of(existing));

        orderProcessingService.updateOrderStatus(event.orderId(), OrderStatus.FAILED);

        assertThat(existing.getStatus()).isEqualTo(OrderStatus.FAILED);
        verify(orderRepository).save(existing);
    }
}
