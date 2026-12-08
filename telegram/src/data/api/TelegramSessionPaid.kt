package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.InputInvoiceMessage
import dev.g000sha256.tdl.dto.PaidReactionTypeRegular
import kotlinx.coroutines.CancellationException

/**
 * Telegram's paid actions. Both charge Stars, so the UI always asks first;
 * these methods only perform the request the reader confirmed.
 */
internal suspend fun TelegramSession.sendPaidReactionImpl(
    providerDialogId: String,
    messageId: Long,
    starCount: Long
): Result<Unit> {
    if (starCount <= 0) {
        return Result.failure(IllegalArgumentException("A paid reaction needs at least one star"))
    }

    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    return try {
        when (
            val added = client.addPendingPaidMessageReaction(
                chatId = chatId,
                messageId = messageId,
                starCount = starCount,
                type = PaidReactionTypeRegular()
            )
        ) {
            is TdlResult.Failure -> return Result.failure(added.toSessionException())
            is TdlResult.Success -> Unit
        }

        // The amount stays pending until committed; committing is what sends
        // the reaction and charges the stars.
        when (
            val committed = client.commitPendingPaidMessageReactions(
                chatId = chatId,
                messageId = messageId
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(committed.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

/**
 * Buys a channel post's hidden media. Telegram answers with a Stars payment
 * form; pass no credentials because the price is paid from the star balance.
 */
internal suspend fun TelegramSession.purchasePaidMediaImpl(
    providerDialogId: String,
    messageId: Long
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))
    val invoice = InputInvoiceMessage(chatId = chatId, messageId = messageId)

    return try {
        val form = when (val result = client.getPaymentForm(inputInvoice = invoice)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        when (
            val paid = client.sendPaymentForm(
                inputInvoice = invoice,
                paymentFormId = form.id,
                orderInfoId = "",
                shippingOptionId = "",
                credentials = null,
                tipAmount = 0
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(paid.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}
