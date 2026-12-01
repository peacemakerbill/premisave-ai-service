package com.premisave.ai.support;

import com.premisave.ai.agent.AgentRunner;
import com.premisave.ai.agent.AgentService;
import com.premisave.ai.agent.ConversationService;
import com.premisave.ai.agent.PromptBuilder;
import com.premisave.ai.catalog.ApiCatalog;
import com.premisave.ai.catalog.ServiceRegistry;
import com.premisave.ai.llm.ProviderId;
import com.premisave.ai.llm.ProviderRouter;
import com.premisave.ai.mail.ActionReceipts;
import com.premisave.ai.mail.EmailComposer;
import com.premisave.ai.mail.EmailTemplates;
import com.premisave.ai.prefs.PreferenceService;
import com.premisave.ai.security.Principal;
import com.premisave.ai.security.RateLimiter;
import com.premisave.ai.settings.SecretBox;
import com.premisave.ai.settings.SettingsCatalog;
import com.premisave.ai.settings.SettingsService;
import com.premisave.ai.tools.CallApiTool;
import com.premisave.ai.tools.CreateReportTool;
import com.premisave.ai.tools.DescribeApiTool;
import com.premisave.ai.tools.SearchApiTool;
import com.premisave.ai.tools.ServiceGateway;
import com.premisave.ai.tools.Tool;
import com.premisave.ai.tools.ToolPolicy;
import com.premisave.ai.tools.ToolRegistry;

import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** The whole agent wired together in memory: a scripted model, a fake network, in memory stores and the real tools. Runs happen on the calling thread. */
public class Fixture {

    public static final String BLOCKED = "/auth/signin,/auth/signup,/security/**,/internal/**,/**/admin/settings,/**/admin/settings/**,/**/webhook,/**/test-token";

    public final MockEnvironment env = new MockEnvironment();
    public final InMemorySettingStore settingRows = new InMemorySettingStore();
    public final InMemoryChatStore chats = new InMemoryChatStore();
    public final InMemoryLibraryStore library = new InMemoryLibraryStore();
    public final InMemoryPreferenceStore prefRows = new InMemoryPreferenceStore();
    public final ScriptedLlm llm = new ScriptedLlm(ProviderId.ANTHROPIC);
    public final FakeTransport http = new FakeTransport();
    public final SettingsService settings;
    public final PreferenceService prefs;
    public final ApiCatalog catalog;
    public final ToolPolicy policy;
    public final ServiceGateway gateway;
    public final ToolRegistry tools;
    public final ProviderRouter router;
    public final AgentRunner runner;
    public final FakeMailer mailer = new FakeMailer();
    public final EmailComposer composer = new EmailComposer(new EmailTemplates(""));
    public final ConversationService conversations;
    public final AgentService agent;
    public final List<Tool> extraTools = new ArrayList<>();

    public final Principal alice = new Principal(Principal.Kind.PREMISAVE, "user-alice", "alice@example.com", "CLIENT", "tok-alice", null);
    public final Principal bob = new Principal(Principal.Kind.PREMISAVE, "user-bob", "bob@example.com", "CLIENT", "tok-bob", null);

    public Fixture() {
        this(List.of());
    }

    public Fixture(List<Tool> more) {
        env.withProperty("ai.provider", "ANTHROPIC")
                .withProperty("ai.anthropic.api-key", "sk-ant-test-key-0001")
                .withProperty("ai.anthropic.model", "claude-test")
                .withProperty("ai.anthropic.base-url", "https://anthropic.test")
                .withProperty("ai.max-steps", "6")
                .withProperty("ai.confirm-mode", "WRITES")
                .withProperty("ai.history-messages", "40")
                .withProperty("ai.blocked-paths", BLOCKED)
                .withProperty("ai.rate-limit-per-minute", "0")
                .withProperty("ai.timezone", "Africa/Nairobi");
        for (String id : ServiceRegistry.IDS) {
            env.withProperty("ai.services." + id + ".url", "http://" + id + ".test");
        }
        settings = new SettingsService(settingRows, new SecretBox("test-encryption-key"), new SettingsCatalog(), env);
        prefs = new PreferenceService(prefRows, settings);
        catalog = new ApiCatalog((Path) null);
        policy = new ToolPolicy(settings);
        gateway = new ServiceGateway(new ServiceRegistry(env), http);
        List<Tool> all = new ArrayList<>();
        all.add(new CallApiTool(catalog, gateway, policy, settings, library));
        all.add(new SearchApiTool(catalog, policy));
        all.add(new DescribeApiTool(catalog));
        all.add(new CreateReportTool(library));
        all.addAll(more);
        tools = new ToolRegistry(all, settings);
        router = new ProviderRouter(settings, List.of(llm));
        runner = new AgentRunner(chats, library, router, tools, policy, new PromptBuilder(catalog, settings, prefs), settings, new ActionReceipts(mailer, composer, prefs));
        conversations = new ConversationService(chats);
        agent = new AgentService(chats, library, conversations, runner, router, settings, new RateLimiter(Clock.systemUTC()), Runnable::run);
    }

    public Fixture with(String key, String value) {
        env.withProperty(key, value);
        settings.refresh();
        return this;
    }
}
