package ru.slie.luna.plugins.gravity.mcp;

import ru.slie.luna.ai.mcp.LunaMcpContext;
import ru.slie.luna.ai.mcp.LunaMcpParam;
import ru.slie.luna.ai.mcp.LunaMcpTool;
import ru.slie.luna.exception.ValidateException;
import ru.slie.luna.issue.workflow.Workflow;
import ru.slie.luna.issue.workflow.WorkflowManager;
import ru.slie.luna.issue.workflow.action.WorkflowActionConditionGroup;
import ru.slie.luna.issue.workflow.draft.WorkflowActionBuilder;
import ru.slie.luna.issue.workflow.draft.WorkflowBuilder;
import ru.slie.luna.plugins.gravity.model.WorkflowFunctionType;
import ru.slie.luna.user.User;

import java.util.HashMap;
import java.util.Map;

import static ru.slie.luna.ai.mcp.McpServerTarget.ADMIN;
import static ru.slie.luna.plugins.gravity.workflow.AbstractGravityFunction.*;

public class GravityWorkflowTools {
    private final WorkflowManager workflows;

    public GravityWorkflowTools(WorkflowManager workflows) {
        this.workflows = workflows;
    }

    public record SavedScript(Long workflowId, Long draftId, int actionId, String type, boolean published) {}

    @LunaMcpTool(target = ADMIN, destructive = true, openWorld = true,
            description = "Add an inline Gravity Groovy condition, validator or postfunction to a workflow transition. "
                    + "Saves a draft without publishing. Inspect adminListWorkflows and adminGetWorkflow first. "
                    + "For bindings and examples see adminReadPluginGuide(id='ru.slie.luna.plugins.gravity:groovy').")
    public SavedScript gravityAddWorkflowScript(LunaMcpContext context,
            @LunaMcpParam(description = "Original workflow ID for a new draft, or explicit draft ID to edit one.") Long workflowId,
            @LunaMcpParam(description = "Transition ID in that workflow.") int actionId,
            @LunaMcpParam(description = "condition, validator or postfunction") String type,
            @LunaMcpParam(description = "Trusted Groovy. Return boolean for a condition, throw ValidateException for rejection.") String script,
            @LunaMcpParam(required = false, description = "Short purpose shown in Gravity.") String note,
            @LunaMcpParam(required = false, description = "Conditions only. Existing group ID, defaults to root. Check AND/OR first.") String groupId
    ) throws ValidateException {
        User admin = context.requireAdmin();
        WorkflowFunctionType kind = WorkflowFunctionType.fromString(type);
        if (kind == null) {
            throw new IllegalArgumentException("Expected condition, validator or postfunction.");
        }
        if (groupId != null && kind != WorkflowFunctionType.CONDITION) {
            throw new IllegalArgumentException("groupId is only valid for conditions.");
        }
        Map<String, String> params = new HashMap<>();
        params.put(SCRIPT_KEY, GravityScriptTools.requireScript(script));
        params.put(SCRIPT_SOURCE, SOURCE_INLINE);
        if (note != null && !note.isBlank()) {
            params.put(SCRIPT_NOTE, note);
        }

        Workflow workflow = workflows.getById(workflowId)
                .orElseThrow(() -> new IllegalArgumentException("Workflow not found: " + workflowId));
        if (workflow.getOriginalId() == null) {
            workflows.getDraft(workflow).ifPresent(draft -> {
                throw new IllegalStateException("Draft already exists. Inspect it with adminGetWorkflow and use workflowId="
                        + draft.getId() + " to edit it explicitly.");
            });
        }
        // newBuilder creates an unsaved draft for originals and edits the supplied draft otherwise.
        WorkflowBuilder draft = workflows.newBuilder(workflow);
        if (draft.getOriginalId() == null) {
            throw new IllegalStateException("Expected a workflow draft.");
        }
        WorkflowActionBuilder action = draft.getActionById(actionId);
        if (action == null) {
            throw new IllegalArgumentException("Transition not found: " + actionId);
        }
        switch (kind) {
            case CONDITION -> {
                // Luna falls back to the root for unknown IDs, which could change the intended logic.
                if (groupId != null && !containsGroup(action.getConditions(), groupId)) {
                    throw new IllegalArgumentException("Condition group not found: " + groupId);
                }
                action.addCondition(kind.getClassName(), params, groupId);
            }
            case VALIDATOR -> action.addValidator(kind.getClassName(), params);
            case POSTFUNCTION -> action.addPostfunction(kind.getClassName(), params);
        }
        workflows.save(admin, draft);
        return new SavedScript(draft.getOriginalId(), draft.getId(), actionId, type, false);
    }

    private static boolean containsGroup(WorkflowActionConditionGroup group, String id) {
        return group != null && (id.equals(group.getId())
                || group.getItems().stream().anyMatch(child -> containsGroup(child, id)));
    }
}
