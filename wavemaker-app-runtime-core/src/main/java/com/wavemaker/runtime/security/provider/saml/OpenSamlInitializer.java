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

import java.io.IOException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;

import org.springframework.security.saml2.core.OpenSamlInitializationService;

/**
 * Initializes OpenSAML with the JDK DocumentBuilderFactory. The xercesImpl jar needed by antisamy registers itself as
 * the JAXP provider, and OpenSAML 5 sets jdk.xml.* attributes on its parser pools that Xerces rejects.
 */
final class OpenSamlInitializer {

    private static final String DOCUMENT_BUILDER_FACTORY_SERVICE = "META-INF/services/javax.xml.parsers.DocumentBuilderFactory";

    private OpenSamlInitializer() {
    }

    static void initialize() {
        Thread thread = Thread.currentThread();
        ClassLoader contextClassLoader = thread.getContextClassLoader();
        ClassLoader parent = contextClassLoader != null ? contextClassLoader : OpenSamlInitializer.class.getClassLoader();
        thread.setContextClassLoader(new JdkDocumentBuilderFactoryClassLoader(parent));
        try {
            OpenSamlInitializationService.initialize();
        } finally {
            thread.setContextClassLoader(contextClassLoader);
        }
    }

    private static class JdkDocumentBuilderFactoryClassLoader extends ClassLoader {

        JdkDocumentBuilderFactoryClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        public URL getResource(String name) {
            return DOCUMENT_BUILDER_FACTORY_SERVICE.equals(name) ? null : super.getResource(name);
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            return DOCUMENT_BUILDER_FACTORY_SERVICE.equals(name) ? Collections.emptyEnumeration() : super.getResources(name);
        }
    }
}
