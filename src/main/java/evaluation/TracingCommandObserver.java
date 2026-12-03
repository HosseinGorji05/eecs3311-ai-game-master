package evaluation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import engine.commands.ActionProposal;
import engine.commands.ActionResult;
import engine.commands.ActionType;
import engine.commands.GameCommand;
import engine.core.CommandObserver;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Objects;

/**
 * Records one tool observation per command the rules engine processes, for KUMA: the engine commands (move,
 * take, attack, ...) are the game's tools, and the engine decides each one. A command the engine rejects
 * (the mode does not allow it, or it fails validation) is recorded too, with {@code success: false} and the
 * engine's reason, because that refusal is what the player sees.
 *
 * <p>The span ({@code execute_tool <type>}, kind INTERNAL) carries only attributes the KUMA 0.3.10 receiver
 * accepts on an execute_tool span: {@code gen_ai.operation.name=execute_tool}, {@code gen_ai.tool.name} (the
 * action type in lower case), {@code gen_ai.tool.call.arguments} (built from the {@link ActionProposal}:
 * {@code {"target": ..., "second_target": ...}}, each only when present) and {@code gen_ai.tool.call.result}
 * ({@code {"success": ..., "message": ...}} from the {@link ActionResult}). Commands that never reach the engine
 * (a proposal without its target, or the CLI words save, load, map, journal, accept, ...) have no span.
 */
final class TracingCommandObserver implements CommandObserver {

    static final String TOOL_NAME = "gen_ai.tool.name";
    static final String ARGUMENTS = "gen_ai.tool.call.arguments";
    static final String RESULT = "gen_ai.tool.call.result";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final ActiveTrace trace;
    private final Deque<Span> open = new ArrayDeque<>();

    TracingCommandObserver(ActiveTrace trace) {
        this.trace = Objects.requireNonNull(trace, "trace");
    }

    @Override
    public void commandStarted(ActionProposal proposal, GameCommand command) {
        ActionType type = proposal != null ? proposal.getType() : command.getType();
        String tool = type.name().toLowerCase(Locale.ROOT);
        Span span = trace.tracer().spanBuilder("execute_tool " + tool)
                .setSpanKind(SpanKind.INTERNAL)
                .setAttribute(TracingLlmClient.OPERATION, "execute_tool")
                .setAttribute(TOOL_NAME, tool)
                .setAttribute(ARGUMENTS, arguments(proposal))
                .startSpan();
        open.push(span);
    }

    @Override
    public void commandFinished(ActionProposal proposal, GameCommand command, ActionResult result) {
        Span span = open.poll();
        if (span == null) {
            return;
        }
        span.setAttribute(RESULT, result(result));
        span.setStatus(StatusCode.OK);
        span.end();
    }

    /**
     * Ends any span whose command never finished (the command threw), with status ERROR, so no span is left
     * open after an input. Called by the session after every input.
     */
    void endOpenSpans() {
        Span span;
        while ((span = open.poll()) != null) {
            span.setStatus(StatusCode.ERROR, "the command did not finish");
            span.end();
        }
    }

    /** The proposal's targets as a JSON object; {@code {}} without a proposal or targets. */
    static String arguments(ActionProposal proposal) {
        JsonObject arguments = new JsonObject();
        if (proposal != null) {
            if (proposal.getTarget() != null) {
                arguments.addProperty("target", proposal.getTarget());
            }
            if (proposal.getSecondTarget() != null) {
                arguments.addProperty("second_target", proposal.getSecondTarget());
            }
        }
        return GSON.toJson(arguments);
    }

    /** {@code {"success": ..., "message": ...}}. */
    static String result(ActionResult result) {
        JsonObject json = new JsonObject();
        json.addProperty("success", result.isSuccess());
        json.addProperty("message", result.getMessage());
        return GSON.toJson(json);
    }
}
