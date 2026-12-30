package com.modernizer.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class ExternalWorkerInspectionTest {
    private static final String IMAGE="sha256:"+"a".repeat(64);
    private static ObjectNode fixture() throws Exception {
        return (ObjectNode)new ObjectMapper().readTree("""
            {"Image":"%s","Config":{"User":"10001:10001","Entrypoint":["/opt/modernizer/run-artifacts.sh"],"Env":["HOME=/work"]},
            "HostConfig":{"NetworkMode":"none","ReadonlyRootfs":true,"Privileged":false,"Binds":null,"Devices":[],
            "Memory":3221225472,"MemorySwap":3221225472,"NanoCpus":2000000000,"PidsLimit":256,"CapDrop":["ALL"],
            "SecurityOpt":["no-new-privileges=true"],"Tmpfs":{"/work":"rw,size=1900m","/tmp":"rw,size=64m"}},
            "Mounts":[]}
            """.formatted(IMAGE));
    }
    @Test void acceptsExpectedPolicyAndRejectsAlteredConfiguration() throws Exception {
        ExternalWorker.verify(fixture(),IMAGE);
        for(String property:java.util.List.of("NetworkMode","ReadonlyRootfs","Privileged","Memory","PidsLimit","CapDrop","Tmpfs")) {
            var node=fixture();
            ((ObjectNode)node.path("HostConfig")).remove(property);
            if(property.equals("Privileged")) ((ObjectNode)node.path("HostConfig")).put(property,true);
            assertThrows(IOException.class,()->ExternalWorker.verify(node,IMAGE),property);
        }
        var mount=fixture(); mount.withArray("Mounts").addObject().put("Type","bind");
        assertThrows(IOException.class,()->ExternalWorker.verify(mount,IMAGE));
        var secret=fixture(); ((ObjectNode)secret.path("Config")).withArray("Env").add("AZURE_TOKEN=example");
        assertThrows(IOException.class,()->ExternalWorker.verify(secret,IMAGE));
        assertThrows(IOException.class,()->ExternalWorker.verify(fixture(),"sha256:"+"b".repeat(64)));
    }
}
