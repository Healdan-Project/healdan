// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

/**
 * Removes LogicalDOC's REST web services (Admin app Stage 2 spec section 9.1), as {@link SoapRemover} removes SOAP.
 * After every plugin context's XML is read and before any bean is built, it removes each bean definition that would
 * build a CXF JAX-RS server: upstream's {@code context-webservice.xml} declares one with {@code jaxrs:server} for each
 * of {@code /services/rest/*} and {@code /services/mobile/comments}, which CXF makes a
 * {@code JAXRSServerFactoryBean}. It matches by type, as Spring predicts it, never by id, so a REST server upstream
 * adds later goes too. {@code RestRemoverTest} checks that CXF's Spring bus serves nothing at all.
 * <p>
 * Healdan's API ({@code healdan-api}'s {@code ApiServlet}) runs its own JAX-RS server on a bus of its own, built in
 * code, not from a Spring bean, so nothing here touches it. What stays of CXF is the Spring bus and CE's
 * {@code /services} servlet, which serves nothing, and the REST services' classes, which no server calls; WebDAV, CMIS
 * and anything under {@code /services} are answered 404 before they run ({@link GoneServicesFilter}). There's no
 * setting: REST never comes back.
 */
@Component
public class RestRemover implements BeanDefinitionRegistryPostProcessor, BeanClassLoaderAware {

	/**
	 * The types whose definitions build a REST server, by name, as healdan-core doesn't compile against CXF's JAX-RS
	 * frontend
	 */
	static final List<String> REST_TYPES = List.of("org.apache.cxf.jaxrs.JAXRSServerFactoryBean");

	private static final Logger log = LoggerFactory.getLogger(RestRemover.class);

	private ClassLoader classLoader = ClassUtils.getDefaultClassLoader();

	@Override
	public void setBeanClassLoader(ClassLoader classLoader) {
		this.classLoader = classLoader;
	}

	@Override
	public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
		if (!(registry instanceof ListableBeanFactory factory)) {
			log.warn("Can't remove LogicalDOC's REST web services from a {}", registry.getClass().getName());
			return;
		}

		List<String> removed = new ArrayList<>();
		for (String typeName : REST_TYPES) {
			Class<?> type = load(typeName);
			if (type == null) {
				log.warn("Can't load {}, so REST servers of that type aren't removed", typeName);
				continue;
			}
			// Without making any bean: a FactoryBean's product type isn't asked for
			for (String name : factory.getBeanNamesForType(type, true, false)) {
				String beanName = BeanFactoryUtils.transformedBeanName(name);
				if (registry.containsBeanDefinition(beanName)) {
					registry.removeBeanDefinition(beanName);
					removed.add(beanName);
				}
			}
		}
		if (!removed.isEmpty())
			log.info("Removed LogicalDOC's REST web services: {}", String.join(", ", removed));
	}

	/**
	 * Loads a class without initialising it
	 *
	 * @param className the class's name
	 *
	 * @return the class, or {@code null} when it can't be loaded
	 */
	private Class<?> load(String className) {
		try {
			return ClassUtils.forName(className, classLoader);
		} catch (ClassNotFoundException | LinkageError e) {
			return null;
		}
	}
}
