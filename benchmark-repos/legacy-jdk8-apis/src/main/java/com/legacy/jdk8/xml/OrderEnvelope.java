package com.legacy.jdk8.xml;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlElement;
import javax.xml.bind.annotation.XmlRootElement;

@XmlRootElement(name = "order")
@XmlAccessorType(XmlAccessType.FIELD)
public class OrderEnvelope {

    @XmlElement(required = true)
    private String orderId;

    @XmlElement(required = true)
    private String customer;

    @XmlElement
    private long totalCents;

    public OrderEnvelope() {
    }

    public OrderEnvelope(String orderId, String customer, long totalCents) {
        this.orderId = orderId;
        this.customer = customer;
        this.totalCents = totalCents;
    }

    public String getOrderId() {
        return orderId;
    }

    public void setOrderId(String orderId) {
        this.orderId = orderId;
    }

    public String getCustomer() {
        return customer;
    }

    public void setCustomer(String customer) {
        this.customer = customer;
    }

    public long getTotalCents() {
        return totalCents;
    }

    public void setTotalCents(long totalCents) {
        this.totalCents = totalCents;
    }
}
