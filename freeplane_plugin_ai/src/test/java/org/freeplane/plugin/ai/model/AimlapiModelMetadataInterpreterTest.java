package org.freeplane.plugin.ai.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class AimlapiModelMetadataInterpreterTest {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AimlapiModelMetadataInterpreter interpreter = new AimlapiModelMetadataInterpreter();

    @Test
    public void acceptsOnlyChatCompletionsModelsAndLeavesToolCallingUnknown() throws Exception {
        AIModelCapabilities chat = interpreter.interpret(item("openai/chat-completions"));
        AIModelCapabilities image = interpreter.interpret(item("openai/image-generations"));
        AIModelCapabilities anthropic = interpreter.interpret(item("anthropic/messages"));
        AIModelCapabilities untyped = interpreter.interpret(item(null));

        assertThat(chat.getTextOutput()).isEqualTo(CapabilitySupport.SUPPORTED);
        assertThat(chat.getToolCalling()).isEqualTo(CapabilitySupport.UNKNOWN);
        assertThat(image.getTextOutput()).isEqualTo(CapabilitySupport.UNSUPPORTED);
        assertThat(anthropic.getTextOutput()).isEqualTo(CapabilitySupport.UNSUPPORTED);
        assertThat(untyped).isEqualTo(AIModelCapabilities.UNKNOWN);
    }

    private OpenAIModelItem item(String type) throws Exception {
        String typeField = type == null ? "" : ",\"type\":\"" + type + "\"";
        return objectMapper.readValue("{\"id\":\"vendor/model\"" + typeField + "}", OpenAIModelItem.class);
    }
}
