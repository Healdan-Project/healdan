// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.apache.cxf.Bus;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.endpoint.ServerRegistry;
import org.apache.cxf.jaxrs.JAXRSServerFactoryBean;
import org.apache.cxf.jaxrs.spring.JAXRSServerFactoryBeanDefinitionParser.SpringJAXRSServerFactoryBean;
import org.apache.cxf.jaxws.JaxWsServerFactoryBean;
import org.junit.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;

import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.util.spring.Context;

public class RestRemoverTest extends AbstractHealdanTestCase {

	/** CE's REST servers, which context-webservice.xml declares */
	private static final List<String> REST_SERVERS = List.of("restAuth", "restDocument", "restFolder", "restSearch",
			"restTag", "restBookmark", "restSystem", "restDocumentMetadata", "commentservice");

	/**
	 * The real context, which loads the web services' XML: none of CE's REST servers is built, and CXF's Spring bus,
	 * the one CE's /services servlet serves, has no server at all, REST or SOAP. healdan-api's RestRemovedTest checks
	 * the API's own server, which is no Spring bean, still answers.
	 */
	@Test
	public void testTheContextHasNoRestServers() {
		for (String id : REST_SERVERS)
			assertFalse(id, Context.get().containsBean(id));
		assertEquals(0, Context.get().getBeansOfType(JAXRSServerFactoryBean.class).size());

		List<Server> servers = Context.get(Bus.class).getExtension(ServerRegistry.class).getServers();
		assertTrue(servers.stream().map(s -> s.getEndpoint().getEndpointInfo().getAddress()).toList().toString(),
				servers.isEmpty());
	}

	/**
	 * By type, as Spring predicts it, whatever the id: a JAX-RS server, and the one CXF's jaxrs:server makes, go; a
	 * SOAP server (SoapRemover's), anything else, and a bean a factory bean's method makes, whose type Spring can't
	 * predict without making the factory, stay
	 */
	@Test
	public void testRemovesRestServersOnly() {
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		factory.registerBeanDefinition("aRestServer", new RootBeanDefinition(JAXRSServerFactoryBean.class));
		factory.registerBeanDefinition("aSpringRestServer",
				new RootBeanDefinition(SpringJAXRSServerFactoryBean.class));
		factory.registerBeanDefinition("aSoapServer", new RootBeanDefinition(JaxWsServerFactoryBean.class));
		factory.registerBeanDefinition("somethingElse", new RootBeanDefinition(StringBuilder.class));
		RootBeanDefinition noClass = new RootBeanDefinition();
		noClass.setFactoryBeanName("somethingElse");
		noClass.setFactoryMethodName("toString");
		factory.registerBeanDefinition("madeByAFactory", noClass);

		new RestRemover().postProcessBeanDefinitionRegistry(factory);

		assertEquals(List.of("aSoapServer", "somethingElse", "madeByAFactory"),
				List.of(factory.getBeanDefinitionNames()));
		assertEquals(List.of("org.apache.cxf.jaxrs.JAXRSServerFactoryBean"), RestRemover.REST_TYPES);
	}
}
