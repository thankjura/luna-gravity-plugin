package ru.slie.luna.plugins.gravity.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import ru.slie.luna.ai.mcp.LunaMcpContext;
import ru.slie.luna.issue.IssueManager;
import ru.slie.luna.issue.MutableIssue;
import ru.slie.luna.issue.worklog.Worklog;
import ru.slie.luna.issue.worklog.WorklogBuilder;
import ru.slie.luna.issue.worklog.WorklogExtensionManager;
import ru.slie.luna.issue.worklog.WorklogManager;
import ru.slie.luna.locale.I18nResolver;
import ru.slie.luna.permission.PermissionKey;
import ru.slie.luna.permission.PermissionManager;
import ru.slie.luna.plugins.gravity.script.ScriptRunnerService;
import ru.slie.luna.system.ComponentAccessor;
import ru.slie.luna.user.User;
import ru.slie.luna.user.UserManager;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorklogGuideTest {
    @Test
    void runsPublishedExampleWithPreviewTwoBatchesAndResume() throws Exception {
        String script;
        try (var guide = getClass().getResourceAsStream("/ai/gravity.md")) {
            assertNotNull(guide);
            script = new String(guide.readAllBytes(), StandardCharsets.UTF_8).split("```groovy")[1].split("```")[0];
        }
        var context = mock(LunaMcpContext.class);
        when(context.requireAdmin()).thenReturn(mock(User.class));
        var tools = new GravityScriptTools(new ScriptRunnerService(mock(I18nResolver.class), mock(ApplicationEventPublisher.class)));
        var issues = mock(IssueManager.class);
        var issue = mock(MutableIssue.class);
        when(issues.getByKey("DEMO-1")).thenReturn(Optional.of(issue));
        when(issue.getProjectKey()).thenReturn("DEMO");
        when(issue.getKey()).thenReturn("DEMO-1");
        var users = mock(UserManager.class);
        for (long i = 1; i <= 10; i++) {
            var author = mock(User.class);
            when(author.getId()).thenReturn(i);
            when(author.getLogin()).thenReturn("demo" + i);
            when(author.isActive()).thenReturn(true);
            when(users.getByLogin("demo" + i)).thenReturn(Optional.of(author));
        }
        var permissions = mock(PermissionManager.class);
        when(permissions.hasPermission(eq(PermissionKey.CREATE_WORKLOGS), any(User.class), eq(issue))).thenReturn(true);
        var extensions = mock(WorklogExtensionManager.class);
        when(extensions.canCreate(any(), eq(issue))).thenReturn(true);
        var worklogs = mock(WorklogManager.class);
        List<Worklog> saved = new ArrayList<>();
        when(worklogs.getForIssue(issue)).thenReturn(saved);
        List<Integer> sizes = new ArrayList<>();
        when(worklogs.createBatch(anyList(), eq(true), eq(false))).thenAnswer(call -> {
            List<WorklogBuilder> batch = call.getArgument(0);
            sizes.add(batch.size());
            List<Worklog> created = new ArrayList<>();
            for (var builder : batch) {
                assertSame(issue, builder.getIssue());
                assertEquals(Duration.ofMinutes(30), builder.getTimeSpent());
                assertFalse(builder.isSkipDailyLimit());
                var item = mock(Worklog.class);
                when(item.getId()).thenReturn(saved.size() + 1L);
                long authorId = builder.getAuthor().getId();
                when(item.getAuthorId()).thenReturn(authorId);
                when(item.getWorkDate()).thenReturn(builder.getWorkDate());
                when(item.getComment()).thenReturn(builder.getComment());
                saved.add(item);
                created.add(item);
            }
            return created;
        });

        try (var components = mockStatic(ComponentAccessor.class)) {
            components.when(ComponentAccessor::getUserManager).thenReturn(users);
            components.when(ComponentAccessor::getIssueManager).thenReturn(issues);
            components.when(ComponentAccessor::getPermissionManager).thenReturn(permissions);
            components.when(() -> ComponentAccessor.getComponent(WorklogManager.class)).thenReturn(worklogs);
            components.when(() -> ComponentAccessor.getComponent(WorklogExtensionManager.class)).thenReturn(extensions);
            tools.gravityCompileScript(context, script);
            assertTrue(tools.gravityExecuteScript(context, script).result().contains("100"));
            assertTrue(saved.isEmpty());
            String apply = script.replace("def preview = true", "def preview = false");
            tools.gravityExecuteScript(context, apply);
            assertEquals(List.of(50, 50), sizes);
            assertEquals(100, saved.size());
            Set<String> pairs = new HashSet<>();
            for (var item : saved) {
                assertTrue(pairs.add(item.getAuthorId() + "/" + item.getWorkDate()));
                assertTrue(item.getWorkDate().getDayOfMonth() <= 10);
                assertEquals(LocalDate.of(2026, 12, 1), item.getWorkDate().withDayOfMonth(1));
            }
            saved.subList(50, 100).clear();
            tools.gravityExecuteScript(context, apply);
            tools.gravityExecuteScript(context, apply);
            assertEquals(100, saved.size());
            assertEquals(List.of(50, 50, 50), sizes);
        } catch (ru.slie.luna.exception.ValidateException error) {
            fail(error.getErrors().toString(), error);
        }
    }
}
