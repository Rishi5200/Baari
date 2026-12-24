package com.baari.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

@Tag("unit")
class TelegramApiTest {

    private final FakeTelegram telegram = new FakeTelegram();

    @AfterEach
    void close() {
        telegram.close();
    }

    private static TelegramApi api(String token, String url) {
        return new TelegramApi(new TelegramProperties(token, url, 0), new JsonMapper());
    }

    @Test
    void updatesThatAreNotPrivateTextsAreKeptWithoutText() {
        telegram.receiveOther();
        telegram.receive(77, "hello", "hi");
        assertThat(api(FakeTelegram.TOKEN, telegram.url()).updates(0))
                .containsExactly(
                        new TelegramApi.Update(1, null, null, ""), new TelegramApi.Update(2, 77L, "hello", "hi"));
    }

    @Test
    void aFailedConnectionNeverRevealsTheToken() {
        String url = telegram.url();
        telegram.close();
        ChannelUnavailableException e = catchThrowableOfType(
                ChannelUnavailableException.class,
                () -> api(FakeTelegram.TOKEN, url).sendMessage("77", "text"));
        assertThat(e).hasNoCause();
        assertThat(e.toString())
                .contains("sendMessage")
                .doesNotContain("secret")
                .doesNotContain("77");
    }

    @Test
    void tooManyRequestsSaysHowLongToWait() {
        telegram.sendError = "{\"ok\":false,\"error_code\":429,\"description\":\"Too Many Requests\","
                + "\"parameters\":{\"retry_after\":17}}";
        ChannelUnavailableException e = catchThrowableOfType(
                ChannelUnavailableException.class,
                () -> api(FakeTelegram.TOKEN, telegram.url()).sendMessage("77", "text"));
        assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(17));
    }

    @Test
    void aRefusalForOneChatIsNotAnOutage() {
        telegram.sendError = "{\"ok\":false,\"error_code\":403,\"description\":\"Forbidden\"}";
        assertThatThrownBy(() -> api(FakeTelegram.TOKEN, telegram.url()).sendMessage("77", "text"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("403");
    }

    @Test
    void aMistypedTokenStopsTheAppWithoutPrintingIt() {
        assertThatThrownBy(() -> api("my secret", telegram.url()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("my secret");
        assertThat(new TelegramProperties(FakeTelegram.TOKEN, null, null).toString())
                .doesNotContain("secret");
    }

    @Test
    void withoutATokenTelegramIsOff() {
        assertThat(new TelegramProperties(" ", null, null).enabled()).isFalse();
        assertThat(new TelegramProperties(null, null, null).enabled()).isFalse();
    }
}
