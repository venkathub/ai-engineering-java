package com.aiengineering.tool_calling.domain.port;

import com.aiengineering.tool_calling.domain.model.Customer;
import com.aiengineering.tool_calling.domain.model.Order;
import com.aiengineering.tool_calling.domain.model.Product;
import java.util.List;
import java.util.Optional;

/** <b>Port</b>: the shop's own data, which the tools read and change. A real one is a database or other services. */
public interface Shop {
    Optional<Customer> customer(String id);

    List<Order> ordersOf(String customer);

    Optional<Order> order(String id);

    void save(Order order);

    List<Product> products();

    /** Back to the sample data. */
    void reset();
}
