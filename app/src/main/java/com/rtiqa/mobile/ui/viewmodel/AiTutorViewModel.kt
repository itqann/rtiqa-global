package com.rtiqa.mobile.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rtiqa.mobile.data.repository.AiRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

data class ChatMessage(
    val id: String,
    val sender: Sender,
    val text: String,
    val timestamp: String = "الآن"
) {
    enum class Sender { USER, AI }
}

class AiTutorViewModel(
    private val aiRepository: AiRepository = AiRepository()
) : ViewModel() {

    private var request: kotlinx.coroutines.Job? = null
    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())

    fun resetConversation(arabic: Boolean) {
        request?.cancel()
        _inputText.value = ""
        _isLoading.value = false
        _errorMessage.value = null
        val greeting = if (arabic) "مرحبًا! تتوفر إرشادات محلية. تتطلب الإجابات السحابية تفويضًا من الخادم."
            else "Welcome! Local study guidance is available. Online answers require server authorization."
        _messages.value = listOf(ChatMessage("1", ChatMessage.Sender.AI, greeting, if (arabic) "الآن" else "Now"))
    }
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun updateInputText(text: String) {
        _inputText.value = text
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    fun sendMessage(prompt: String = _inputText.value, isArabic: Boolean = true) {
        if (prompt.isBlank() || _isLoading.value) return

        val userMsg = ChatMessage(
            id = System.currentTimeMillis().toString(),
            sender = ChatMessage.Sender.USER,
            text = prompt, timestamp = if (isArabic) "الآن" else "Now"
        )
        _messages.value = _messages.value + userMsg
        _inputText.value = ""
        _isLoading.value = true
        _errorMessage.value = null

        request = viewModelScope.launch {
            try {
                val result = aiRepository.askAiTutor(prompt, isArabic)
                if (!isActive) return@launch
                if (result.error != null) {
                    _errorMessage.value = if (isArabic) "فشل الاتصال السحابي. تم تفعيل المحرك المحلي." else "Cloud connection failed. Local engine activated."
                }
                
                val finalReply = if (result.isOfflineFallback) {
                    result.text + if (isArabic) "\n\n(تم الرد عبر المحرك المحلي ⚡)" else "\n\n(Replied via Local Engine ⚡)"
                } else {
                    result.text
                }
                
                val aiMsg = ChatMessage(
                    id = (System.currentTimeMillis() + 1).toString(),
                    sender = ChatMessage.Sender.AI,
                    text = finalReply, timestamp = if (isArabic) "الآن" else "Now"
                )
                _messages.value = _messages.value + aiMsg
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value = if (isArabic) "عذراً، حدث خطأ غير متوقع." else "Sorry, an unexpected error occurred."
            } finally {
                if (isActive) _isLoading.value = false
            }
        }
    }
}
