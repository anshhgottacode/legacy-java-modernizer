package com.legacy.jdk8.controller;

import com.legacy.jdk8.encoding.TokenCodec;
import com.legacy.jdk8.xml.OrderEnvelope;
import com.legacy.jdk8.xml.OrderXmlMapper;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderExportController {

    private final OrderXmlMapper xmlMapper;
    private final TokenCodec tokenCodec;

    public OrderExportController(OrderXmlMapper xmlMapper, TokenCodec tokenCodec) {
        this.xmlMapper = xmlMapper;
        this.tokenCodec = tokenCodec;
    }

    @PostMapping("/encode")
    public Map<String, String> encodeOrder(@RequestBody OrderEnvelope order) {
        String xml = xmlMapper.toXml(order);
        return Collections.singletonMap("token", tokenCodec.encode(xml));
    }

    @PostMapping("/decode")
    public OrderEnvelope decodeOrder(@RequestBody Map<String, String> payload) {
        String xml = tokenCodec.decode(payload.get("token"));
        return xmlMapper.fromXml(xml);
    }
}
