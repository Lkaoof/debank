package dev.debank.app.util

import com.google.common.truth.Truth.assertThat
import dev.debank.core.api.UnexpectedResponseException
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.ConfirmationPendingException
import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.errors.LoginException
import dev.debank.core.errors.NotAuthenticatedException
import dev.debank.core.errors.PendingConfirmation
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.errors.TransportException
import dev.debank.core.errors.ValidationException
import org.junit.Test

class ErrorMessagesTest {
    @Test
    fun `maps validation errors`() {
        assertThat(
            ErrorMessages.userMessage(ValidationException("INVALID_PHONE", "not a Russian mobile number: '+7900'")),
        ).isEqualTo("Введите российский номер телефона")
        assertThat(
            ErrorMessages.userMessage(ValidationException("INVALID_AMOUNT", "amount must be positive")),
        ).isEqualTo("Проверьте сумму")
        val other = ErrorMessages.userMessage(ValidationException("SOMETHING", "raw internal text"))
        assertThat(other).isEqualTo("Проверьте введённые данные.")
        assertThat(other).doesNotContain("raw internal")
    }

    @Test
    fun `maps transport and session errors`() {
        assertThat(ErrorMessages.userMessage(TransportException("timeout"))).isEqualTo(
            "Нет соединения с банком. Проверьте интернет и повторите.",
        )
        assertThat(ErrorMessages.userMessage(SessionExpiredException("SESSION_EXPIRED"))).isEqualTo(
            "Сессия истекла. Войдите снова.",
        )
        assertThat(ErrorMessages.userMessage(NotAuthenticatedException())).isEqualTo(
            "Сессия истекла. Войдите снова.",
        )
    }

    @Test
    fun `maps login errors with and without bank message`() {
        assertThat(ErrorMessages.userMessage(LoginException("INVALID", "Неверный код"))).isEqualTo("Неверный код")
        assertThat(ErrorMessages.userMessage(LoginException("INVALID", ""))).isEqualTo(
            "Не удалось войти. Проверьте данные и попробуйте снова.",
        )
        assertThat(ErrorMessages.userMessage(LoginException("INVALID", "   "))).isEqualTo(
            "Не удалось войти. Проверьте данные и попробуйте снова.",
        )
    }

    @Test
    fun `redacts secrets in server messages`() {
        assertThat(ErrorMessages.userMessage(LoginException("BAD", "password=secret123"))).isEqualTo(
            "password=***",
        )
        assertThat(ErrorMessages.userMessage(ApiException("ERR", "token=abc&phone=+79001234567"))).isEqualTo(
            "token=***&phone=***",
        )
    }

    @Test
    fun `maps api errors`() {
        assertThat(ErrorMessages.userMessage(ApiException("ERR", "Текст ошибки"))).isEqualTo("Текст ошибки")
        assertThat(ErrorMessages.userMessage(ApiException("ERR", ""))).isEqualTo("Ошибка банка (код ERR)")
    }

    @Test
    fun `maps pending confirmation and unknown errors`() {
        val pending = PendingConfirmation(
            ticket = "ticket",
            initialOperation = "pay",
            confirmationType = "SMSBYID",
            codeLength = 4,
            paymentId = "pid",
        )
        assertThat(ErrorMessages.userMessage(ConfirmationPendingException("WAITING_CONFIRMATION", "", pending)))
            .isEqualTo("Требуется подтверждение операции.")
        assertThat(ErrorMessages.userMessage(RuntimeException("unexpected")))
            .isEqualTo("Произошла ошибка. Попробуйте ещё раз.")
        assertThat(ErrorMessages.userMessage(InvalidPdfException("html", 200, "text/html")))
            .isEqualTo("Банк вернул ответ не в формате PDF (HTTP 200, text/html, HTML).")
        assertThat(ErrorMessages.userMessage(InvalidPdfException("empty")))
            .isEqualTo("Банк вернул ответ не в формате PDF (пустой ответ).")
        assertThat(
            ErrorMessages.userMessage(
                dev.debank.app.data.documents.PdfTooLargeException(40L, 32L),
            ),
        ).isEqualTo("PDF слишком большой для загрузки на устройстве.")
        assertThat(
            ErrorMessages.userMessage(
                UnexpectedResponseException("/v1/x", "invalid base64 (HTTP 200, text/plain, text)"),
            ),
        ).isEqualTo(
            "Банк вернул ответ в неожиданном формате (invalid base64 (HTTP 200, text/plain, text)).",
        )
    }

    @Test
    fun `detects session expiration`() {
        assertThat(ErrorMessages.isSessionExpired(SessionExpiredException("SESSION_EXPIRED"))).isTrue()
        assertThat(ErrorMessages.isSessionExpired(NotAuthenticatedException())).isTrue()
        assertThat(ErrorMessages.isSessionExpired(ApiException("SESSION_EXPIRED"))).isTrue()
        assertThat(ErrorMessages.isSessionExpired(ApiException("NOT_AUTHORIZED"))).isTrue()
        assertThat(ErrorMessages.isSessionExpired(ApiException("invalid_token"))).isTrue()
        assertThat(ErrorMessages.isSessionExpired(ApiException("DEVICE_LINK_REMOVED"))).isTrue()
        assertThat(ErrorMessages.isSessionExpired(ApiException("OTHER_ERROR"))).isFalse()
        assertThat(ErrorMessages.isSessionExpired(TransportException("timeout"))).isFalse()
        assertThat(ErrorMessages.isSessionExpired(ValidationException("INVALID_PHONE", "bad"))).isFalse()
        assertThat(ErrorMessages.isSessionExpired(LoginException("INVALID", "bad"))).isFalse()
    }
}
