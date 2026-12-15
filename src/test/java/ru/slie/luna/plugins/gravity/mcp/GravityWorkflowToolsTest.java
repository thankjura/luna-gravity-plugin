package ru.slie.luna.plugins.gravity.mcp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.slie.luna.ai.mcp.LunaMcpContext;
import ru.slie.luna.exception.ValidateException;
import ru.slie.luna.issue.workflow.Workflow;
import ru.slie.luna.issue.workflow.WorkflowManager;
import ru.slie.luna.issue.workflow.action.WorkflowActionConditionGroup;
import ru.slie.luna.issue.workflow.draft.WorkflowActionBuilder;
import ru.slie.luna.issue.workflow.draft.WorkflowBuilder;
import ru.slie.luna.plugins.gravity.workflow.GravityScriptCondition;
import ru.slie.luna.plugins.gravity.workflow.GravityScriptPostfunction;
import ru.slie.luna.plugins.gravity.workflow.GravityScriptValidator;
import ru.slie.luna.user.User;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GravityWorkflowToolsTest {
    private final WorkflowManager workflows = mock(WorkflowManager.class);
    private final Workflow original = mock(Workflow.class);
    private final WorkflowBuilder draft = mock(WorkflowBuilder.class);
    private final WorkflowActionBuilder action = mock(WorkflowActionBuilder.class);
    private final User admin = mock(User.class);
    private final LunaMcpContext context = mock(LunaMcpContext.class);
    private final GravityWorkflowTools tools = new GravityWorkflowTools(workflows);

    @BeforeEach
    void setup() {
        when(context.requireAdmin()).thenReturn(admin);
        when(workflows.getById(1L)).thenReturn(Optional.of(original));
        when(original.getOriginalId()).thenReturn(null);
        when(workflows.newBuilder(original)).thenReturn(draft);
        when(draft.getOriginalId()).thenReturn(1L);
        when(draft.getId()).thenReturn(2L);
        when(draft.getActionById(3)).thenReturn(action);
    }

    @Test
    void savesPostfunctionInDraftOnly() throws Exception {
        var saved = tools.gravityAddWorkflowScript(context, 1L, 3, "postfunction", "println issue.key", "trace", null);
        assertEquals(new GravityWorkflowTools.SavedScript(1L, 2L, 3, "postfunction", false), saved);
        verify(action).addPostfunction(GravityScriptPostfunction.class.getName(),
                Map.of("script", "println issue.key", "source", "inline", "note", "trace"));
        verify(workflows).save(admin, draft);
        verify(workflows, never()).applyDraft(any(), any(), any());
    }

    @Test
    void requiresExplicitExistingDraftIdAndValidatesBeforeSave() throws Exception {
        when(workflows.getDraft(original)).thenReturn(Optional.of(draft));
        assertThrows(IllegalStateException.class, () ->
                tools.gravityAddWorkflowScript(context, 1L, 3, "validator", "return", null, null));
        verify(workflows, never()).newBuilder(any());
        when(workflows.getById(2L)).thenReturn(Optional.of(draft));
        when(workflows.newBuilder(draft)).thenReturn(draft);
        when(action.addValidator(anyString(), anyMap())).thenThrow(new ValidateException("script", "syntax"));
        assertThrows(ValidateException.class, () ->
                tools.gravityAddWorkflowScript(context, 2L, 3, "validator", "def x =", null, null));
        verify(action).addValidator(GravityScriptValidator.class.getName(), Map.of("script", "def x =", "source", "inline"));
        verify(workflows, never()).save(any(), any());
    }

    @Test
    void targetsNestedConditionGroupAndRejectsUnknownIds() throws Exception {
        var root = mock(WorkflowActionConditionGroup.class);
        var nested = mock(WorkflowActionConditionGroup.class);
        when(action.getConditions()).thenReturn(root);
        when(root.getItems()).thenReturn(List.of(nested));
        when(nested.getId()).thenReturn("child");
        assertThrows(IllegalArgumentException.class, () ->
                tools.gravityAddWorkflowScript(context, 1L, 3, "condition", "true", null, "unknown"));
        assertThrows(IllegalArgumentException.class, () ->
                tools.gravityAddWorkflowScript(context, 1L, 9, "condition", "true", null, null));
        verify(workflows, never()).save(any(), any());
        tools.gravityAddWorkflowScript(context, 1L, 3, "condition", "true", null, "child");
        verify(action).addCondition(GravityScriptCondition.class.getName(), Map.of("script", "true", "source", "inline"), "child");
        verify(workflows).save(admin, draft);
    }
}
