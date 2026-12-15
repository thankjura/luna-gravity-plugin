package ru.slie.luna.plugins.gravity.mcp;

import ru.slie.luna.ai.mcp.LunaMcpContext;
import ru.slie.luna.ai.mcp.LunaMcpParam;
import ru.slie.luna.ai.mcp.LunaMcpTool;
import ru.slie.luna.exception.ValidateException;
import ru.slie.luna.plugins.gravity.script.ScriptParseErrorException;
import ru.slie.luna.plugins.gravity.script.ScriptRunnerService;
import ru.slie.luna.user.User;

import java.util.HashMap;
import java.util.Map;

import static ru.slie.luna.ai.mcp.McpServerTarget.ADMIN;

public class GravityScriptTools {
    private static final int OUTPUT_LIMIT = 16_384;
    private final ScriptRunnerService runner;

    public GravityScriptTools(ScriptRunnerService runner) {
        this.runner = runner;
    }

    public record Execution(String result, String output, boolean truncated) {}

    @LunaMcpTool(target = ADMIN, destructive = true, openWorld = true,
            description = "Compile trusted Gravity Groovy without calling run(). Compilation can run AST transforms. "
                    + "Does not check dynamic method calls or simulate writes. See gravityDescribeApi.")
    public String gravityCompileScript(LunaMcpContext context,
            @LunaMcpParam(description = "Groovy source with imports.") String script) throws ScriptParseErrorException {
        context.requireAdmin();
        runner.compile(requireScript(script), "GravityCheck.groovy");
        return "Compiled. Script body was not run.";
    }

    @LunaMcpTool(target = ADMIN, destructive = true, openWorld = true,
            description = "Run trusted Groovy in the Luna server JVM with full server access. Bindings: user (admin), log, out. "
                    + "Read adminReadPluginGuide(id='ru.slie.luna.plugins.gravity:groovy') first. "
                    + "Use gravitySearchApi and gravityDescribeApi for installed signatures. Preview bulk changes first. "
                    + "Returns text result and console output. Writes may persist even on error. Never retry blindly.")
    public Execution gravityExecuteScript(LunaMcpContext context,
            @LunaMcpParam(description = "Groovy source. Return a short summary or IDs.") String script) throws ValidateException {
        User admin = context.requireAdmin();
        Map<String, Object> bindings = new HashMap<>();
        bindings.put("user", admin);
        StringBuilder output = new StringBuilder();
        Object value = runner.execute(requireScript(script), bindings, line -> {
            int remaining = OUTPUT_LIMIT + 1 - output.length();
            if (remaining > 0) {
                output.append(line, 0, Math.min(remaining, line.length())).append('\n');
            }
        });
        String result = value == null ? "" : value.toString();
        return new Execution(limit(result), limit(output.toString()),
                result.length() > OUTPUT_LIMIT || output.length() > OUTPUT_LIMIT);
    }

    static String requireScript(String script) {
        if (script == null || script.isBlank()) {
            throw new IllegalArgumentException("Groovy script is required.");
        }
        return script;
    }

    private static String limit(String text) {
        return text.substring(0, Math.min(text.length(), OUTPUT_LIMIT));
    }
}
