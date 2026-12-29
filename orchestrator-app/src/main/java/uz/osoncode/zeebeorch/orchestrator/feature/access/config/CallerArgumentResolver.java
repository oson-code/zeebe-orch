package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.CallerService;

/** Lets controllers take a {@link Caller}. */
@RequiredArgsConstructor
class CallerArgumentResolver implements HandlerMethodArgumentResolver {

    private final ObjectProvider<CallerService> callers;

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == Caller.class;
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container, NativeWebRequest request, WebDataBinderFactory binders) {
        return callers.getObject().current();
    }
}
