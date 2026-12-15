package ru.slie.luna.plugins.gravity.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.support.StaticApplicationContext;
import ru.slie.luna.ai.mcp.LunaMcpContext;
import ru.slie.luna.ai.mcp.LunaMcpTool;
import ru.slie.luna.ai.mcp.McpServerTarget;
import ru.slie.luna.exception.ValidateException;
import ru.slie.luna.issue.worklog.WorklogManager;
import ru.slie.luna.locale.I18nResolver;
import ru.slie.luna.plugins.gravity.script.ScriptParseErrorException;
import ru.slie.luna.plugins.gravity.script.ScriptRunnerService;
import ru.slie.luna.plugins.gravity.script.groovy.index.ClassIndex;
import ru.slie.luna.system.ApplicationProperties;
import ru.slie.luna.user.User;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GravityMcpTest {
    private final LunaMcpContext context = mock(LunaMcpContext.class);
    private final GravityScriptTools scripts = new GravityScriptTools(
            new ScriptRunnerService(mock(I18nResolver.class), mock(ApplicationEventPublisher.class)));

    @Test
    void allToolsTargetAdminAndCheckBeforeDoingAnything() {
        var denied = new SecurityException("No admin scope");
        when(context.requireAdmin()).thenThrow(denied);
        int count = 0;
        for (Object provider : List.of(scripts, new GravityApiTools(null, null), new GravityWorkflowTools(null))) {
            for (var method : provider.getClass().getDeclaredMethods()) {
                var tool = method.getAnnotation(LunaMcpTool.class);
                if (tool == null) continue;
                count++;
                assertEquals(McpServerTarget.ADMIN, tool.target());
                assertEquals(provider instanceof GravityApiTools, tool.readOnly());
                Object[] args = new Object[method.getParameterCount()];
                args[0] = context;
                for (int i = 1; i < args.length; i++) {
                    if (method.getParameterTypes()[i] == int.class) args[i] = 1;
                }
                var error = assertThrows(InvocationTargetException.class, () -> method.invoke(provider, args));
                assertSame(denied, error.getCause());
            }
        }
        assertEquals(5, count);
    }

    @Test
    void compileDoesNotRunBodyAndReportsSyntaxErrors() throws Exception {
        when(context.requireAdmin()).thenReturn(mock(User.class));
        scripts.gravityCompileScript(context, "throw new IllegalStateException('must not run')");
        assertThrows(ScriptParseErrorException.class, () -> scripts.gravityCompileScript(context, "def x ="));
        assertThrows(IllegalArgumentException.class, () -> scripts.gravityExecuteScript(context, "  "));
    }

    @Test
    void executesRealGroovyWithCallerAndBoundedOutput() throws Exception {
        User admin = mock(User.class);
        when(admin.getLogin()).thenReturn("operator");
        when(context.requireAdmin()).thenReturn(admin);
        var execution = scripts.gravityExecuteScript(context, "println user.login; print 'done'; return 6 * 7");
        assertEquals("42", execution.result());
        assertEquals("operator\ndone\n", execution.output());
        assertFalse(execution.truncated());
        var large = scripts.gravityExecuteScript(context, "println 'a' * 20000; return 'b' * 20000");
        assertTrue(large.truncated());
        assertEquals(16384, large.output().length());
        assertEquals(16384, large.result().length());
    }

    @Test
    void preservesLunaValidationDetails() {
        when(context.requireAdmin()).thenReturn(mock(User.class));
        var error = assertThrows(ValidateException.class, () -> scripts.gravityExecuteScript(context,
                "throw new ru.slie.luna.exception.ValidateException('description', 'Required')"));
        assertEquals("Required", error.getErrors().get("description"));
    }

    @Test
    void discoversActualRuntimeApiAndRestrictsLookupToIndex() {
        when(context.requireAdmin()).thenReturn(mock(User.class));
        var properties = mock(ApplicationProperties.class);
        when(properties.getVersion()).thenReturn("running-version");
        try (var spring = new StaticApplicationContext()) {
            spring.getBeanFactory().registerSingleton("worklogManager", mock(WorklogManager.class));
            spring.refresh();
            var api = new GravityApiTools(new ClassIndex(spring), properties);
            var results = api.gravitySearchApi(context, "Worklog");
            assertEquals("running-version", results.lunaVersion());
            assertTrue(results.types().stream().anyMatch(t -> t.fqn().equals(WorklogManager.class.getName())));
            var description = api.gravityDescribeApi(context, "WorklogManager");
            assertTrue(description.signatures().stream().anyMatch(s -> s.contains("createBatch(")
                    && s.contains("WorklogBuilder> builders") && s.contains("boolean sendNotify")));
            assertEquals(description, api.gravityDescribeApi(context, WorklogManager.class.getName()));
            assertThrows(IllegalArgumentException.class, () -> api.gravityDescribeApi(context, "java.lang.String"));
            assertThrows(IllegalArgumentException.class, () -> api.gravityDescribeApi(context, "other.WorklogManager"));
        }
    }
}
