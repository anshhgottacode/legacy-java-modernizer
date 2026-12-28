package com.legacy.jdk8;

import com.legacy.jdk8.controller.OrderExportController;
import com.legacy.jdk8.encoding.TokenCodec;
import com.legacy.jdk8.xml.OrderEnvelope;
import com.legacy.jdk8.xml.OrderXmlMapper;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit4.SpringRunner;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(SpringRunner.class)
@SpringBootTest
public class LegacyJdk8ApisTest {

    @Autowired
    private OrderExportController controller;

    private TokenCodec tokenCodec;
    private OrderXmlMapper xmlMapper;

    @Before
    public void setUp() {
        this.tokenCodec = new TokenCodec();
        this.xmlMapper = new OrderXmlMapper();
    }

    @Test
    public void tokenCodecRoundTripsUtf8PayloadWithoutNewlines() {
        String input = "order=ORD-1001;customer=Ada Lovelace;note=legacy-base64-encoding-longer-than-76-characters";
        String encoded = tokenCodec.encode(input);
        assertFalse(encoded.contains("\n"));
        assertFalse(encoded.contains("\r"));
        assertEquals(input, tokenCodec.decode(encoded));
    }

    @Test(expected = IllegalArgumentException.class)
    public void tokenCodecRejectsBlankInput() {
        tokenCodec.decode("   ");
    }

    @Test
    public void xmlMapperRoundTripsOrderEnvelope() {
        OrderEnvelope order = new OrderEnvelope("ORD-42", "Grace Hopper", 12500L);
        String xml = xmlMapper.toXml(order);
        assertTrue(xml.contains("<order>"));
        OrderEnvelope decoded = xmlMapper.fromXml(xml);
        assertEquals("ORD-42", decoded.getOrderId());
        assertEquals("Grace Hopper", decoded.getCustomer());
        assertEquals(12500L, decoded.getTotalCents());
    }

    @Test(expected = IllegalArgumentException.class)
    public void xmlMapperRejectsMalformedXml() {
        xmlMapper.fromXml("<order><broken>");
    }

    @Test
    public void controllerEncodesAndDecodesOrderEndToEnd() {
        OrderEnvelope original = new OrderEnvelope("ORD-99", "Linus", 4200L);
        Map<String, String> encoded = controller.encodeOrder(original);
        OrderEnvelope restored = controller.decodeOrder(Collections.singletonMap("token", encoded.get("token")));
        assertEquals("ORD-99", restored.getOrderId());
        assertEquals("Linus", restored.getCustomer());
        assertEquals(4200L, restored.getTotalCents());
    }
}
