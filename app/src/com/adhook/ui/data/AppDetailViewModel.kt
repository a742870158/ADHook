package com.adhook.ui.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.adhook.config.subscription.RuleMutationOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val snapshot: AppDetailSnapshot? = null,
    val error: String? = null,
    val notice: String? = null
)

class AppDetailViewModel(
    private val repository: ConsoleRepository,
    private val testScope: CoroutineScope? = null
) : ViewModel() {
    private val scope get() = testScope ?: viewModelScope
    private val mutableState = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = mutableState
    private var packageName: String? = null
    private var loadJob: Job? = null
    private var generation = 0L
    private var visible = false
    private var statsJob: Job? = null

    fun setVisible(value: Boolean) {
        visible = value
        observeStats()
    }

    private fun observeStats() {
        statsJob?.cancel()
        statsJob = null
        val requested = packageName ?: return
        val pkg = mutableState.value.snapshot?.packageName ?: requested
        if (!visible) return
        statsJob = scope.launch {
            repository.observeRuntimeStats(pkg).collect {
                if (packageName == requested) refresh(showLoading = false)
            }
        }
    }

    fun open(pkg: String) {
        val changed = pkg != packageName
        packageName = pkg
        refresh(changed)
        if (changed) observeStats()
    }

    fun refresh(clear: Boolean = false, showLoading: Boolean = true) {
        val pkg = packageName ?: return
        val request = ++generation
        loadJob?.cancel()
        mutableState.value = DetailUiState(
            loading = showLoading || clear || mutableState.value.snapshot == null,
            snapshot = if (clear) null else mutableState.value.snapshot,
            notice = mutableState.value.notice
        )
        loadJob = scope.launch {
            try {
                val loaded = repository.loadDetail(pkg)
                if (request == generation) {
                    val previousTarget = mutableState.value.snapshot?.packageName ?: pkg
                    mutableState.value = DetailUiState(false, loaded, notice = mutableState.value.notice)
                    if (previousTarget != loaded.packageName) observeStats()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (request == generation) mutableState.value = mutableState.value.copy(loading = false, error = error.message ?: "加载失败")
            }
        }
    }

    fun inspector(enabled: Boolean) = change { repository.setInspectorEnabledDetailed(it, enabled) }
    fun feature(id: String, enabled: Boolean) = change { repository.setFeatureEnabledDetailed(it, id, enabled) }
    fun rule(id: String, enabled: Boolean) = change { repository.setRuleEnabledDetailed(it, id, enabled) }
    fun remove(id: String) = change(successNotice = "已删除规则") { repository.removeRuleDetailed(it, id) }

    fun updateRule(
        id: String,
        name: String,
        targetValue: String,
        parentDepth: Int,
        parentResId: String,
        activityFilter: String,
        maxTextLength: Int
    ) = change(successNotice = "规则已更新") { pkg ->
        repository.updatePickerRuleDetailed(pkg, id, name, targetValue, parentDepth, parentResId, activityFilter, maxTextLength)
    }

    fun dismissError() { mutableState.value = mutableState.value.copy(error = null) }
    fun dismissNotice() { mutableState.value = mutableState.value.copy(notice = null) }

    private fun change(successNotice: String? = null, action: suspend (String) -> RuleMutationOutcome) {
        val requested = packageName ?: return
        val pkg = mutableState.value.snapshot?.takeIf { !mutableState.value.loading }?.packageName ?: return
        viewModelScope.launch {
            try {
                val result = action(pkg)
                if (packageName == requested) {
                    when {
                        result.success -> {
                            if (successNotice != null) {
                                mutableState.value = mutableState.value.copy(notice = successNotice)
                            }
                            refresh(showLoading = false)
                        }
                        result.alreadyAbsent -> {
                            mutableState.value = mutableState.value.copy(
                                notice = result.errorMessage ?: "该规则已不存在，已刷新列表"
                            )
                            refresh(showLoading = false)
                        }
                        else -> {
                            mutableState.value = mutableState.value.copy(
                                error = result.errorMessage ?: "保存失败，请重试"
                            )
                        }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (packageName == requested) mutableState.value = mutableState.value.copy(error = error.message ?: "保存失败")
            }
        }
    }
}
