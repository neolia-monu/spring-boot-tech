package io.nexuspay.auth.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.ldap.DefaultSpringSecurityContextSource;
import org.springframework.security.ldap.authentication.BindAuthenticator;
import org.springframework.security.ldap.authentication.LdapAuthenticationProvider;
import org.springframework.security.ldap.userdetails.DefaultLdapAuthoritiesPopulator;

import java.util.List;

@Configuration
public class LdapSecurityConfig {

    @Bean
    public DefaultSpringSecurityContextSource ldapContextSource(
            @Value("${spring.ldap.urls:ldap://localhost:389}") String ldapUrl,
            @Value("${spring.ldap.base:dc=nexuspay,dc=io}") String ldapBase,
            @Value("${spring.ldap.username:cn=admin,dc=nexuspay,dc=io}") String managerDn,
            @Value("${spring.ldap.password:admin}") String managerPassword
    ) {
        String normalizedBase = ldapBase == null ? "" : ldapBase.trim();
        String cleanUrl = ldapUrl.endsWith("/") ? ldapUrl.substring(0, ldapUrl.length() - 1) : ldapUrl;
        DefaultSpringSecurityContextSource contextSource = new DefaultSpringSecurityContextSource(List.of(cleanUrl), normalizedBase);
        contextSource.setUserDn(managerDn);
        contextSource.setPassword(managerPassword);
        contextSource.afterPropertiesSet();
        return contextSource;
    }

    @Bean
    public AuthenticationManager authenticationManager(DefaultSpringSecurityContextSource contextSource) {
        BindAuthenticator bindAuthenticator = new BindAuthenticator(contextSource);
        bindAuthenticator.setUserDnPatterns(new String[]{"uid={0},ou=people"});

        DefaultLdapAuthoritiesPopulator authoritiesPopulator =
                new DefaultLdapAuthoritiesPopulator(contextSource, "ou=groups");
        authoritiesPopulator.setGroupSearchFilter("(uniqueMember={0})");
        authoritiesPopulator.setGroupRoleAttribute("cn");
        authoritiesPopulator.setRolePrefix("");
        authoritiesPopulator.setSearchSubtree(true);
        authoritiesPopulator.setIgnorePartialResultException(true);

        LdapAuthenticationProvider provider = new LdapAuthenticationProvider(bindAuthenticator, authoritiesPopulator);
        return new ProviderManager(provider);
    }
}
