package ru.slie.luna.plugins.gravity.mcp;

import ru.slie.luna.ai.mcp.LunaMcpContext;
import ru.slie.luna.ai.mcp.LunaMcpParam;
import ru.slie.luna.ai.mcp.LunaMcpTool;
import ru.slie.luna.plugins.gravity.script.groovy.index.ClassEntry;
import ru.slie.luna.plugins.gravity.script.groovy.index.ClassIndex;
import ru.slie.luna.plugins.gravity.script.groovy.index.ClassSource;
import ru.slie.luna.system.ApplicationProperties;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static ru.slie.luna.ai.mcp.McpServerTarget.ADMIN;

public class GravityApiTools {
    private final ClassIndex index;
    private final ApplicationProperties properties;

    public GravityApiTools(ClassIndex index, ApplicationProperties properties) {
        this.index = index;
        this.properties = properties;
    }

    public record Search(String lunaVersion, List<ClassEntry> types) {}
    public record Description(String lunaVersion, ClassEntry type, List<String> signatures) {}

    @LunaMcpTool(target = ADMIN, readOnly = true, idempotent = true,
            description = "Search public types from the running luna-api by simple name prefix. "
                    + "bean indicates a detected service interface for ru.slie.luna.system.ComponentAccessor.getComponent(Type). "
                    + "Use gravityDescribeApi for signatures.")
    public Search gravitySearchApi(LunaMcpContext context,
            @LunaMcpParam(description = "Type prefix, e.g. Worklog, Issue, ComponentAccessor.") String query) {
        context.requireAdmin();
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Type prefix is required.");
        }
        return new Search(properties.getVersion(), index.search(query.strip(), 40, e -> e.source() == ClassSource.API));
    }

    @LunaMcpTool(target = ADMIN, readOnly = true, idempotent = true,
            description = "Describe public constructors, fields and methods, including inherited methods and parameter names "
                    + "when available, from the installed Luna API. Use before writing Gravity Groovy.")
    public Description gravityDescribeApi(LunaMcpContext context,
            @LunaMcpParam(description = "Exact simple or fully qualified type from gravitySearchApi.") String className) {
        context.requireAdmin();
        String name = className.strip();
        String simple = name.substring(name.lastIndexOf('.') + 1);
        List<ClassEntry> matches = index.bySimpleName(simple).stream()
                .filter(e -> e.source() == ClassSource.API && (name.equals(simple) || name.equals(e.fqn())))
                .toList();
        if (matches.size() != 1) {
            throw new IllegalArgumentException("Expected one public Luna API type. Use gravitySearchApi and pass the full name.");
        }
        ClassEntry entry = matches.getFirst();
        Class<?> type = index.load(entry.fqn());
        if (type == null) {
            throw new IllegalStateException("Cannot load " + entry.fqn());
        }
        List<String> members = new ArrayList<>();
        for (var field : type.getFields()) {
            if (!field.isSynthetic()) {
                members.add(field.toGenericString());
            }
        }
        for (var constructor : type.getConstructors()) {
            if (!constructor.isSynthetic()) {
                members.add(signature(constructor));
            }
        }
        for (Method method : type.getMethods()) {
            if (!method.isSynthetic() && method.getDeclaringClass() != Object.class) {
                members.add(signature(method));
            }
        }
        members.sort(String::compareTo);
        return new Description(properties.getVersion(), entry, members);
    }

    private static String signature(Executable member) {
        String prefix = Modifier.isStatic(member.getModifiers()) ? "static " : "";
        String name = member instanceof Method method
                ? method.getGenericReturnType().getTypeName() + " " + method.getName()
                : member.getDeclaringClass().getSimpleName();
        String parameters = Arrays.stream(member.getParameters()).map(Object::toString).collect(Collectors.joining(", "));
        String exceptions = Arrays.stream(member.getGenericExceptionTypes()).map(Type::getTypeName)
                .collect(Collectors.joining(", "));
        return prefix + name + "(" + parameters + ")" + (exceptions.isEmpty() ? "" : " throws " + exceptions);
    }
}
