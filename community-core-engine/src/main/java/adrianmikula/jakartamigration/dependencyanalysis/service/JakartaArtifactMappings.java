package adrianmikula.jakartamigration.dependencyanalysis.service;

import java.util.HashMap;
import java.util.Map;

/**
 * Static artifact and group name mappings used for fuzzy matching of Jakarta
 * equivalents. Extracted from {@link ImprovedMavenCentralLookupService} to keep
 * the service under the file-size limit.
 */
final class JakartaArtifactMappings {

    private JakartaArtifactMappings() {
    }

    // Common artifact name mappings for fuzzy matching
    static final Map<String, String> ARTIFACT_MAPPINGS = new HashMap<>();
    static {
        // Standard Jakarta EE API mappings
        ARTIFACT_MAPPINGS.put("javax.servlet-api", "jakarta.servlet-api");
        ARTIFACT_MAPPINGS.put("javax.servlet.jsp-api", "jakarta.servlet.jsp-api");
        ARTIFACT_MAPPINGS.put("javax.servlet.jsp.jstl-api", "jakarta.servlet.jsp.jstl-api");
        ARTIFACT_MAPPINGS.put("javax.persistence-api", "jakarta.persistence-api");
        ARTIFACT_MAPPINGS.put("javax.transaction-api", "jakarta.transaction-api");
        ARTIFACT_MAPPINGS.put("javax.validation-api", "jakarta.validation-api");
        ARTIFACT_MAPPINGS.put("javax.inject", "jakarta.inject");
        ARTIFACT_MAPPINGS.put("javax.annotation-api", "jakarta.annotation-api");
        ARTIFACT_MAPPINGS.put("javax.ejb-api", "jakarta.ejb-api");
        ARTIFACT_MAPPINGS.put("javax.faces-api", "jakarta.faces-api");
        ARTIFACT_MAPPINGS.put("javax.jms-api", "jakarta.jms-api");
        ARTIFACT_MAPPINGS.put("javax.json-api", "jakarta.json-api");
        ARTIFACT_MAPPINGS.put("javax.websocket-api", "jakarta.websocket-api");
        ARTIFACT_MAPPINGS.put("javax.xml.bind-api", "jakarta.xml.bind-api");
        ARTIFACT_MAPPINGS.put("javax.xml.ws-api", "jakarta.xml.ws-api");
        ARTIFACT_MAPPINGS.put("javax.ws.rs-api", "jakarta.ws.rs-api");
        ARTIFACT_MAPPINGS.put("javax.mail-api", "jakarta.mail-api");
        ARTIFACT_MAPPINGS.put("javax.enterprise.cdi-api", "jakarta.enterprise.cdi-api");
        ARTIFACT_MAPPINGS.put("javax.security.enterprise-api", "jakarta.security.enterprise-api");
        ARTIFACT_MAPPINGS.put("jaxb-api", "jakarta.xml.bind-api");
        ARTIFACT_MAPPINGS.put("jaxws-api", "jakarta.xml.ws-api");
        ARTIFACT_MAPPINGS.put("javax.json.bind-api", "jakarta.json.bind-api");

        // Spring Framework Ecosystem mappings (Boot 2.x → 3.x, Framework 5.x → 6.x)
        ARTIFACT_MAPPINGS.put("spring-boot-starter-web", "spring-boot-starter-web");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-data-jpa", "spring-boot-starter-data-jpa");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-validation", "spring-boot-starter-validation");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-websocket", "spring-boot-starter-websocket");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-mail", "spring-boot-starter-mail");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-jersey", "spring-boot-starter-jersey");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-webflux", "spring-boot-starter-webflux");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-data-rest", "spring-boot-starter-data-rest");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-security", "spring-boot-starter-security");
        ARTIFACT_MAPPINGS.put("spring-boot-starter-test", "spring-boot-starter-test");
        ARTIFACT_MAPPINGS.put("spring-data-jpa", "spring-data-jpa");
        ARTIFACT_MAPPINGS.put("spring-data-rest", "spring-data-rest");
        ARTIFACT_MAPPINGS.put("spring-security-config", "spring-security-config");
        ARTIFACT_MAPPINGS.put("spring-security-web", "spring-security-web");
        ARTIFACT_MAPPINGS.put("spring-web", "spring-web");
        ARTIFACT_MAPPINGS.put("spring-webmvc", "spring-webmvc");

        // JAX-RS Implementation mappings
        // Jersey: com.sun.jersey → org.glassfish.jersey
        ARTIFACT_MAPPINGS.put("jersey-core", "jersey-core");
        ARTIFACT_MAPPINGS.put("jersey-client", "jersey-client");
        ARTIFACT_MAPPINGS.put("jersey-server", "jersey-server");
        ARTIFACT_MAPPINGS.put("jersey-servlet", "jersey-container-servlet");
        // RESTEasy version-specific Jakarta compatibility
        ARTIFACT_MAPPINGS.put("resteasy-jaxrs", "resteasy-core");
        ARTIFACT_MAPPINGS.put("resteasy-client", "resteasy-client");
        ARTIFACT_MAPPINGS.put("resteasy-spring", "resteasy-spring");
        // Apache CXF complex artifact restructurings
        ARTIFACT_MAPPINGS.put("cxf-rt-frontend-jaxrs", "cxf-rt-frontend-jaxrs");
        ARTIFACT_MAPPINGS.put("cxf-rt-transports-http", "cxf-rt-transports-http");
        ARTIFACT_MAPPINGS.put("cxf-rt-rs-client", "cxf-rt-rs-client");

        // Enterprise Framework mappings
        ARTIFACT_MAPPINGS.put("wicket-core", "wicket-core");
        ARTIFACT_MAPPINGS.put("wicket-spring", "wicket-spring");
        ARTIFACT_MAPPINGS.put("mybatis-spring-boot-starter", "mybatis-spring-boot-starter");
        ARTIFACT_MAPPINGS.put("hibernate-validator", "hibernate-validator");
        ARTIFACT_MAPPINGS.put("hibernate-core", "hibernate-core");
        ARTIFACT_MAPPINGS.put("hibernate-entitymanager", "hibernate-core");

        // Bridge artifacts that support both javax and jakarta
        ARTIFACT_MAPPINGS.put("validation-api", "jakarta.validation-api");
        ARTIFACT_MAPPINGS.put("jsr250-api", "jakarta.annotation-api");
        ARTIFACT_MAPPINGS.put("javax.annotation-api", "jakarta.annotation-api");

        // Critical artifacts detected in real-world projects
        ARTIFACT_MAPPINGS.put("javax.json", "jakarta.json"); // GlassFish JSON implementation
        ARTIFACT_MAPPINGS.put("jaxb-runtime", "jaxb-runtime"); // Eclipse JAXB runtime
        ARTIFACT_MAPPINGS.put("arquillian-protocol-servlet", "arquillian-protocol-servlet"); // Arquillian testing
        ARTIFACT_MAPPINGS.put("tomee-embedded", "tomee-embedded"); // Apache TomEE
        ARTIFACT_MAPPINGS.put("wildfly-arquillian-container-remote", "wildfly-arquillian-container-remote"); // WildFly testing
        ARTIFACT_MAPPINGS.put("wildfly-arquillian-container-managed", "wildfly-arquillian-container-managed"); // WildFly testing
        ARTIFACT_MAPPINGS.put("shrinkwrap-resolver-impl-maven", "shrinkwrap-resolver-impl-maven"); // ShrinkWrap resolver
    }

    // Common group name mappings for fuzzy matching
    static final Map<String, String> GROUP_MAPPINGS = new HashMap<>();
    static {
        // Standard Jakarta EE group mappings
        GROUP_MAPPINGS.put("javax.servlet", "jakarta.servlet");
        GROUP_MAPPINGS.put("javax.persistence", "jakarta.persistence");
        GROUP_MAPPINGS.put("javax.transaction", "jakarta.transaction");
        GROUP_MAPPINGS.put("javax.validation", "jakarta.validation");
        GROUP_MAPPINGS.put("javax.inject", "jakarta.inject");
        GROUP_MAPPINGS.put("javax.annotation", "jakarta.annotation");
        GROUP_MAPPINGS.put("javax.ejb", "jakarta.ejb");
        GROUP_MAPPINGS.put("javax.faces", "jakarta.faces");
        GROUP_MAPPINGS.put("javax.jms", "jakarta.jms");
        GROUP_MAPPINGS.put("javax.json", "jakarta.json");
        GROUP_MAPPINGS.put("javax.websocket", "jakarta.websocket");
        GROUP_MAPPINGS.put("javax.xml.bind", "jakarta.xml.bind");
        GROUP_MAPPINGS.put("javax.xml.ws", "jakarta.xml.ws");
        GROUP_MAPPINGS.put("javax.ws.rs", "jakarta.ws.rs");
        GROUP_MAPPINGS.put("javax.mail", "jakarta.mail");
        GROUP_MAPPINGS.put("javax.enterprise", "jakarta.enterprise");
        GROUP_MAPPINGS.put("javax.security", "jakarta.security");
        GROUP_MAPPINGS.put("javax.servlet.jsp", "jakarta.servlet.jsp");
        GROUP_MAPPINGS.put("javax.servlet.jsp.jstl", "jakarta.servlet.jsp.jstl");
        GROUP_MAPPINGS.put("javax.json.bind", "jakarta.json.bind");
        GROUP_MAPPINGS.put("javax.xml.soap", "jakarta.xml.soap");

        // Spring Framework Ecosystem group mappings
        // Spring Boot and Framework stay in org.springframework.boot|framework groups
        GROUP_MAPPINGS.put("org.springframework.boot", "org.springframework.boot");
        GROUP_MAPPINGS.put("org.springframework", "org.springframework");
        GROUP_MAPPINGS.put("org.springframework.data", "org.springframework.data");
        GROUP_MAPPINGS.put("org.springframework.security", "org.springframework.security");

        // JAX-RS Implementation group mappings
        // Jersey: com.sun.jersey → org.glassfish.jersey
        GROUP_MAPPINGS.put("com.sun.jersey", "org.glassfish.jersey");
        GROUP_MAPPINGS.put("com.sun.jersey.contribs", "org.glassfish.jersey.ext");
        // RESTEasy stays in org.jboss.resteasy
        GROUP_MAPPINGS.put("org.jboss.resteasy", "org.jboss.resteasy");
        // Apache CXF stays in org.apache.cxf
        GROUP_MAPPINGS.put("org.apache.cxf", "org.apache.cxf");

        // Enterprise Framework group mappings
        // Apache Wicket moved from org.apache.wicket to different structure
        GROUP_MAPPINGS.put("org.apache.wicket", "org.apache.wicket");
        // MyBatis Spring Boot stays in org.mybatis.spring.boot
        GROUP_MAPPINGS.put("org.mybatis.spring.boot", "org.mybatis.spring.boot");
        GROUP_MAPPINGS.put("org.mybatis", "org.mybatis");
        // Hibernate stays in org.hibernate
        GROUP_MAPPINGS.put("org.hibernate", "org.hibernate");
        GROUP_MAPPINGS.put("org.hibernate.validator", "org.hibernate.validator");

        // Critical groups detected in real-world projects
        GROUP_MAPPINGS.put("org.glassfish", "org.eclipse.ee4j"); // GlassFish JSON → Eclipse EE4J
        GROUP_MAPPINGS.put("org.glassfish.jaxb", "org.glassfish.jaxb"); // JAXB runtime stays same
        GROUP_MAPPINGS.put("org.jboss.arquillian.protocol", "org.jboss.arquillian.protocol"); // Arquillian stays same
        GROUP_MAPPINGS.put("org.apache.tomee", "org.apache.tomee"); // TomEE stays same
        GROUP_MAPPINGS.put("org.wildfly.arquillian", "org.wildfly.arquillian"); // WildFly Arquillian stays same
        GROUP_MAPPINGS.put("org.jboss.shrinkwrap.resolver", "org.jboss.shrinkwrap.resolver"); // ShrinkWrap stays same
    }
}
