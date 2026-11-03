/*******************************************************************************
 * Copyright (C) 2026 WaveMaker, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 ******************************************************************************/
package com.wavemaker.runtime.security.provider.saml;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.opensaml.core.xml.XMLObject;
import org.opensaml.core.xml.config.XMLObjectProviderRegistrySupport;
import org.opensaml.saml.saml2.core.Assertion;
import org.opensaml.saml.saml2.core.NameID;
import org.opensaml.saml.saml2.core.Response;
import org.opensaml.saml.saml2.core.Subject;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.saml2.provider.service.authentication.OpenSaml5AuthenticationProvider;
import org.springframework.security.saml2.provider.service.authentication.Saml2AuthenticatedPrincipal;
import org.springframework.security.saml2.provider.service.authentication.Saml2Authentication;
import org.springframework.security.saml2.provider.service.authentication.Saml2AuthenticationToken;
import org.springframework.security.saml2.provider.service.registration.RelyingPartyRegistration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

public class OpenSamlConfigTest {

    @Test
    public void principalCarriesRelyingPartyRegistrationId() throws Exception {
        assertEquals("org.apache.xerces.jaxp.DocumentBuilderFactoryImpl", DocumentBuilderFactory.newInstance().getClass().getName());
        Converter<OpenSaml5AuthenticationProvider.ResponseToken, ?> converter = converter();
        RelyingPartyRegistration registration = RelyingPartyRegistration.withRegistrationId("saml")
            .entityId("https://app.example.com/saml/metadata")
            .assertionConsumerServiceLocation("https://app.example.com/login/saml2/sso/saml")
            .assertingPartyMetadata(party -> party.entityId("https://idp.example.com")
                .singleSignOnServiceLocation("https://idp.example.com/sso"))
            .build();

        Constructor<OpenSaml5AuthenticationProvider.ResponseToken> constructor = OpenSaml5AuthenticationProvider.ResponseToken.class
            .getDeclaredConstructor(Response.class, Saml2AuthenticationToken.class);
        constructor.setAccessible(true);
        OpenSaml5AuthenticationProvider.ResponseToken responseToken = constructor.newInstance(response("john"),
            new Saml2AuthenticationToken(registration, "response"));

        Saml2Authentication authentication = (Saml2Authentication) converter.convert(responseToken);

        Saml2AuthenticatedPrincipal principal = assertInstanceOf(Saml2AuthenticatedPrincipal.class, authentication.getPrincipal());
        assertEquals("john", principal.getName());
        assertEquals("saml", principal.getRelyingPartyRegistrationId());
    }

    @SuppressWarnings("unchecked")
    private static Converter<OpenSaml5AuthenticationProvider.ResponseToken, ?> converter() throws Exception {
        Method method = OpenSamlConfig.class.getDeclaredMethod("customAuthenticationConverter");
        method.setAccessible(true);
        return (Converter<OpenSaml5AuthenticationProvider.ResponseToken, ?>) method.invoke(new OpenSamlConfig());
    }

    private static Response response(String nameId) {
        NameID nameID = build(NameID.DEFAULT_ELEMENT_NAME);
        nameID.setValue(nameId);
        Subject subject = build(Subject.DEFAULT_ELEMENT_NAME);
        subject.setNameID(nameID);
        Assertion assertion = build(Assertion.DEFAULT_ELEMENT_NAME);
        assertion.setID("assertion-1");
        assertion.setSubject(subject);
        Response response = build(Response.DEFAULT_ELEMENT_NAME);
        response.getAssertions().add(assertion);
        return response;
    }

    @SuppressWarnings("unchecked")
    private static <T extends XMLObject> T build(QName elementName) {
        return (T) XMLObjectProviderRegistrySupport.getBuilderFactory().getBuilder(elementName).buildObject(elementName);
    }
}
