package com.cainanbt.softwares.controleja.configs;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProdConfigurationTest {

    @Test
    void apiDocumentationIsOffInProduction() {
        Properties prod = load("application-prod.yaml");
        assertEquals("false", String.valueOf(prod.get("springdoc.api-docs.enabled")));
        assertEquals("false", String.valueOf(prod.get("springdoc.swagger-ui.enabled")));
    }

    @Test
    void mailRequiresStartTls() {
        assertEquals("true",
                String.valueOf(load("application.yaml").get("spring.mail.properties.mail.smtp.starttls.required")));
    }

    private static Properties load(String file) {
        var factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource(file));
        return factory.getObject();
    }
}
