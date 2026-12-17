package com.neighbortrade.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.List;
import java.util.Set;

/** Opt-in local contract export; disabled in the normal runtime by default. */
@Configuration
@ConditionalOnProperty(name="springdoc.api-docs.enabled",havingValue="true")
public class OpenApiConfiguration {
    @Bean OpenAPI neighborTradeApi() {
        return new OpenAPI().info(new Info().title("NeighborTrade 已实现接口").version("0.1.0")
                .description("真实 Spring MVC 路由与 DTO 导出。Long ID 须无损解析；当前通知仅 IN_APP。业务状态门禁见专项契约。"))
                .components(new Components().addSecuritySchemes("bearerAuth",new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
    @Bean OperationCustomizer neighborTradeOperations() {
        return (operation,handler) -> {
            String controller=handler.getBeanType().getSimpleName(), method=handler.getMethod().getName();
            operation.setOperationId(controller.replace("Controller","")+"_"+method);
            boolean publicApi=("AvatarController".equals(controller) && method.equals("portrait")) || Set.of("PeopleController","PublicCreditController","DiscoveryController","PublicProductController","CategoryController","ProductImageController","HealthController").contains(controller)
                    || controller.equals("AuthController") && Set.of("register","login").contains(method)
                    || controller.equals("ReviewController") && method.equals("summary");
            operation.setSecurity(publicApi ? List.of() : List.of(new SecurityRequirement().addList("bearerAuth")));
            PreAuthorize role=AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(),PreAuthorize.class);
            if(role==null)role=AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(),PreAuthorize.class);
            String note=role==null?"数据归属和状态约束仍由应用服务验证。":"角色门禁："+role.value()+"；数据归属和状态约束仍由应用服务验证。";
            operation.setDescription((operation.getDescription()==null?"":operation.getDescription()+"\n")+note);
            if(!publicApi){operation.getResponses().addApiResponse("401",new ApiResponse().description("未认证或登录失效"));operation.getResponses().addApiResponse("403",new ApiResponse().description("角色或业务访问权限不足"));}
            operation.getResponses().addApiResponse("400",new ApiResponse().description("参数校验不通过"));
            operation.getResponses().addApiResponse("409",new ApiResponse().description("业务状态、版本或幂等内容冲突；需刷新后明确重新确认"));
            if(controller.equals("ProductImageController") || handler.getMethod().getGenericReturnType().getTypeName().contains("byte[]")) {
                var binary=new io.swagger.v3.oas.models.media.StringSchema().format("binary");
                operation.getResponses().addApiResponse("200",new ApiResponse().description("受状态与权限约束的商品图片")
                        .content(new io.swagger.v3.oas.models.media.Content()
                                .addMediaType("image/jpeg",new io.swagger.v3.oas.models.media.MediaType().schema(binary))
                                .addMediaType("image/png",new io.swagger.v3.oas.models.media.MediaType().schema(binary))));
            }
            return operation;
        };
    }
}
