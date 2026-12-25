package app.aisle.ui.receipt

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.OcrFrame
import app.aisle.core.receipt.Receipt
import app.aisle.core.receipt.ReceiptParser
import app.aisle.data.ShoppingRepository
import app.aisle.data.asTheTillCounts
import app.aisle.data.countedWith
import app.aisle.data.isStored
import app.aisle.ui.shelf.parsePrice
import app.aisle.ui.shelf.priceInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.math.abs

/** All calls come from the main thread. */
class ReceiptViewModel(
    private val shopping: ShoppingRepository,
    private val saved: SavedStateHandle,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val uptime: () -> Long = SystemClock::uptimeMillis,
) : ViewModel(), ReceiptActions {
    private val _state = MutableStateFlow(ReceiptState())
    val state: StateFlow<ReceiptState> = _state.asStateFlow()

    /** What each photo gave, top to bottom. */
    private var parts: List<Receipt> = emptyList()

    /** All of them together, with the user's corrections. */
    private var receipt: Receipt? = null

    /** The list when the check began. Saving prices must not make the differences it found go away. */
    private var list: List<Expected>? = null

    /** Once its prices were replaced by those of the receipt, the list as it is now would hide every difference. */
    private var listIsFixed = false
    private var isCorrected = false

    /** The first part was made of several photos, because of corrections. */
    private var isMerged = false

    /** The buttons at the bottom change under the thumb, so the second tap of a double tap would finish the trip. */
    private var buttonsChangedAt = Long.MIN_VALUE / 2

    init {
        saved.get<String>(SAVED)?.let(SavedReceipt::from)?.let { before ->
            parts = before.parts()
            receipt = before.whole()
            list = before.list()
            isCorrected = before.isCorrected
            isMerged = before.isMerged
            listIsFixed = before.listIsFixed
            val edit = saved.get<String>(EDIT)?.let { runCatching { Json.decodeFromString<LineEdit>(it) }.getOrNull() }
            _state.update { it.withParts().copy(isAiming = parts.isEmpty(), savedPrices = before.savedPrices, edit = edit) }
            viewModelScope.launch { compare() }
        }
    }

    // --- photos ----------------------------------------------------------------------------------------------------

    fun onShown() = _state.update { it.copy(isTakingPhoto = false) }

    fun takingPhoto() = _state.update { it.copy(isTakingPhoto = true, problem = null) }

    fun photoNotTaken() = _state.update { it.copy(isTakingPhoto = false, problem = PhotoProblem.NOT_TAKEN) }

    fun photoTaken(photo: ImageBitmap) = _state.update { it.copy(isTakingPhoto = false, photo = photo) }

    /** Can be started again for the same photo when it was cut off. */
    suspend fun readPhoto(text: suspend () -> OcrFrame) {
        val photo = state.value.photo ?: return
        val read = try {
            withContext(worker) { ReceiptParser.parse(text()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Aisle", "A receipt could not be read", e)
            null
        }
        if (state.value.photo !== photo) return
        if (read != null) parts += read
        _state.update {
            it.withParts().copy(
                photo = null, isAiming = read == null,
                problem = if (read == null) PhotoProblem.NOTHING_READ else null,
            )
        }
        save()
    }

    private fun ReceiptState.withParts() = copy(parts = this@ReceiptViewModel.parts.map(::partRead), retakesAll = isMerged && this@ReceiptViewModel.parts.size == 1)

    private fun partRead(part: Receipt) = PartRead(part.lines.size, part.totalCents != null || part.subtotalCents != null, part.lines.lastOrNull())

    override fun addPhoto() {
        leaveCheck()
        _state.update { it.withParts().copy(isAiming = true, problem = null) }
        save()
    }

    override fun retake() {
        parts = parts.dropLast(1)
        if (parts.isEmpty()) isMerged = false
        _state.update { it.withParts().copy(isAiming = true, problem = null) }
        save()
    }

    /** One step back. False when there is none left on this screen. */
    fun back(): Boolean = when {
        state.value.edit != null -> true.also { cancelEdit() }
        state.value.check != null -> true.also {
            leaveCheck()
            _state.update { it.withParts().copy(isAiming = false) }
            save()
        }
        state.value.canStepBack -> true.also { _state.update { it.copy(isAiming = false, photo = null, problem = null) } }
        else -> false
    }

    private fun leaveCheck() {
        val corrected = receipt
        if (isCorrected && corrected != null) {
            isMerged = isMerged || parts.size > 1
            parts = listOf(corrected)
            isCorrected = false
        }
        receipt = null
        if (!listIsFixed) list = null
        keepEdit(null)
        _state.update { it.copy(check = null, removed = null, savedPrices = null) }
    }

    // --- the check -------------------------------------------------------------------------------------------------

    override fun check() {
        if (parts.isEmpty() || state.value.isBusy) return
        _state.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            if (!listIsFixed) list = shopping.activeTrip.first()?.items.orEmpty().asTheTillCounts().map {
                Expected(it.id, it.name, it.quantity, it.priceCents, it.multiBuy, it.priceIsRemembered, inTrolley = it.pickedAtMillis != null)
            }
            receipt = withContext(worker) { ReceiptParser.merge(parts) }
            compare()
            buttonsChangedAt = uptime()
            _state.update { it.copy(isBusy = false) }
            save()
        }
    }

    private suspend fun compare() {
        val whole = receipt ?: return
        val expected = list ?: return
        val check = withContext(worker) { checkReceipt(whole, expected) }
        if (whole === receipt) _state.update { it.copy(check = check) }
    }

    private fun correct(change: (Receipt) -> Receipt) {
        receipt = change(receipt ?: return)
        isCorrected = true
        buttonsChangedAt = uptime()
        keepEdit(null)
        _state.update { it.copy(savedPrices = null) }
        save()
        viewModelScope.launch { compare() }
    }

    override fun editLine(index: Int) {
        val line = receipt?.lines?.getOrNull(index) ?: return
        keepEdit(LineEdit(index, line.name, line.quantity, priceInput(abs(line.totalCents))))
    }

    override fun setLinePrice(price: String) = keepEdit(state.value.edit?.copy(price = price, isUnreadable = false))

    override fun cancelEdit() = keepEdit(null)

    private fun keepEdit(edit: LineEdit?) {
        saved[EDIT] = edit?.let { Json.encodeToString(it) }
        _state.update { it.copy(edit = edit) }
    }

    override fun saveLine() {
        val edit = state.value.edit ?: return
        val typed = parsePrice(edit.price) ?: return keepEdit(edit.copy(isUnreadable = true))
        _state.update { it.copy(removed = null) }
        correct { r ->
            r.copy(lines = r.lines.mapIndexed { i, line ->
                if (i == edit.index) line.copy(totalCents = if (line.totalCents < 0) -typed else typed) else line
            })
        }
    }

    override fun removeLine() {
        val index = state.value.edit?.index ?: return
        val line = receipt?.lines?.getOrNull(index) ?: return
        _state.update { it.copy(removed = RemovedLine(index, line)) }
        correct { r -> r.copy(lines = r.lines.filterIndexed { i, _ -> i != index }) }
    }

    override fun putLineBack() {
        val removed = state.value.removed ?: return
        _state.update { it.copy(removed = null) }
        correct { r -> r.copy(lines = r.lines.toMutableList().apply { add(removed.index.coerceAtMost(size), removed.line) }) }
    }

    // --- afterwards ------------------------------------------------------------------------------------------------

    override fun usePrices() {
        val prices = state.value.check?.toSave.orEmpty()
        if (prices.isEmpty() || state.value.isBusy || isSecondTap()) return
        _state.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val offers = list.orEmpty().associate { it.id to it.offer }
                val isStored = isStored {
                    val items = shopping.activeTrip.first()?.items.orEmpty()
                    shopping.atOnce {
                        for (p in prices) for (item in items.countedWith(p.itemId)) {
                            shopping.setPrice(item.id, p.priceCents, if (p.keepsOffer) offers[p.itemId] else null)
                        }
                    }
                    listIsFixed = true
                }
                buttonsChangedAt = uptime()
                _state.update { it.copy(isBusy = false, savedPrices = if (isStored) prices.size else null, isNotSaved = !isStored) }
                save()
            }
        }
    }

    override fun skipPrices() {
        if (state.value.isBusy || isSecondTap()) return
        buttonsChangedAt = uptime()
        _state.update { it.copy(savedPrices = 0) }
        save()
    }

    override fun finishTrip(keepUnticked: Boolean) {
        if (state.value.isBusy || isSecondTap()) return
        _state.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val isStored = isStored { shopping.finishTrip(keepUnticked) }
                if (isStored) saved.remove<String>(SAVED)
                _state.update { it.copy(isBusy = false, isFinished = isStored, isNotSaved = !isStored) }
            }
        }
    }

    private fun isSecondTap() = uptime() - buttonsChangedAt < DOUBLE_TAP_MILLIS

    override fun notSavedSeen() = _state.update { it.copy(isNotSaved = false) }

    private fun save() {
        saved[SAVED] = SavedReceipt(parts, receipt, list, state.value.savedPrices, isCorrected, isMerged, listIsFixed).toText()
    }

    private companion object {
        const val SAVED = "receipt"
        const val EDIT = "edit"
        const val DOUBLE_TAP_MILLIS = 500L
    }
}
