package com.legacy.jdk8.xml;

import org.springframework.stereotype.Component;

import javax.xml.bind.JAXBContext;
import javax.xml.bind.JAXBException;
import javax.xml.bind.Marshaller;
import javax.xml.bind.Unmarshaller;
import java.io.StringReader;
import java.io.StringWriter;

@Component
public class OrderXmlMapper {

    private final JAXBContext jaxbContext;

    public OrderXmlMapper() {
        try {
            this.jaxbContext = JAXBContext.newInstance(OrderEnvelope.class);
        } catch (JAXBException ex) {
            throw new IllegalStateException("Unable to initialize JAXBContext", ex);
        }
    }

    public String toXml(OrderEnvelope order) {
        try {
            Marshaller marshaller = jaxbContext.createMarshaller();
            marshaller.setProperty(Marshaller.JAXB_FRAGMENT, Boolean.TRUE);
            StringWriter writer = new StringWriter();
            marshaller.marshal(order, writer);
            return writer.toString();
        } catch (JAXBException ex) {
            throw new IllegalArgumentException("Failed to marshal order to XML", ex);
        }
    }

    public OrderEnvelope fromXml(String xml) {
        if (xml == null || xml.trim().isEmpty()) {
            throw new IllegalArgumentException("xml must not be blank");
        }
        try {
            Unmarshaller unmarshaller = jaxbContext.createUnmarshaller();
            return (OrderEnvelope) unmarshaller.unmarshal(new StringReader(xml));
        } catch (JAXBException ex) {
            throw new IllegalArgumentException("Failed to unmarshal order XML", ex);
        }
    }
}
