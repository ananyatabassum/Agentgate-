package com.agentgate.gateway.mcp;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.Optional;

/**
 * Allows POST /mcp/message?sessionId=... to route to Spring AI's WebMvcSseServerTransportProvider,
 * while POST /mcp/message without sessionId falls through to McpStatelessJsonRpcController.
 */
@Configuration
public class McpRouterConfig {

    @Bean
    public static BeanPostProcessor mcpRouterFunctionFilter() {
        return new BeanPostProcessor() {
            @Override
            @SuppressWarnings("unchecked")
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if ("mvcMcpRouterFunction".equals(beanName) && bean instanceof RouterFunction<?> routerFunction) {
                    RouterFunction<ServerResponse> delegate = (RouterFunction<ServerResponse>) routerFunction;
                    return (RouterFunction<ServerResponse>) request -> {
                        if (request.method() == HttpMethod.POST
                                && "/mcp/message".equals(request.path())
                                && request.param("sessionId").isEmpty()) {
                            return Optional.empty();
                        }
                        return delegate.route(request);
                    };
                }
                return bean;
            }
        };
    }
}
