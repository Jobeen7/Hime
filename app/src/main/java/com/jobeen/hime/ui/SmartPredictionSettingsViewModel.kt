// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jobeen.hime.R
import com.jobeen.hime.base.ngram.UserCollocationStore
import com.jobeen.hime.data.App
import com.jobeen.hime.data.UserFiles
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.RimeEngine
import com.jobeen.hime.engine.rime.core.Rime
import com.jobeen.hime.engine.rime.core.RimeConfig
import com.jobeen.hime.engine.rime.data.DataManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 智能预测设置页状态（C02）：
 * 功能开关沿用候选页已有的预测偏好（[CandidateManager]，同一偏好键，
 * 两页开关实时同步；引擎经偏好监听 dirty 位在下一轮预测即用新值，
 * 不需要重新部署）；模型管理（重新训练／清除／导入导出）走
 * [RimeEngine] 的预测委托，引擎未运行时退回文件直读／直写
 * （学习文件本身即是全部持久态，无引擎时不凭空编造内存态）。
 */
data class SmartPredictionUiState(
    val isEnabled: Boolean = true,
    val engineAvailable: Boolean = false,
    val modelLoaded: Boolean = false,
    val predictModelInstalled: Boolean = false,
    val predictModelSizeBytes: Long = 0L,
    val gramLanguage: String? = null,
    val gramInstalled: Boolean = false,
    val gramSizeBytes: Long = 0L,
    val learningPairs: Int = 0,
    val learningObservations: Long = 0,
    val learningFileBytes: Long = 0L,
    val isBusy: Boolean = false,
    val statusMessage: String = "",
)

class SmartPredictionSettingsViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(SmartPredictionUiState())
    val uiState: StateFlow<SmartPredictionUiState> = _uiState.asStateFlow()

    private fun engine(): RimeEngine? = EngineFactory.current() as? RimeEngine

    private fun collocationFile(context: Context): File =
        File(context.filesDir, UserFiles.USER_COLLOCATIONS_FILE_NAME)

    fun refresh(context: Context) {
        viewModelScope.launch { refreshInternal(context) }
    }

    private suspend fun refreshInternal(context: Context) {
        val enabled = CandidateManager.isPredictionEnabled(context)
        val predictFile = File(App.modelDir, "predict.marisa")
        val predictInstalled = predictFile.isFile
        val predictSize = if (predictInstalled) predictFile.length() else 0L
        val gramLanguage = detectGrammarLanguage()
        val gramFile = gramLanguage?.let { File(DataManager.sharedDataDir, "$it.gram") }
        val gramInstalled = gramFile?.isFile == true
        val gramSize = if (gramInstalled) gramFile!!.length() else 0L
        val eng = engine()
        val (pairs, observations, fileBytes) = withContext(Dispatchers.IO) {
            val s = eng?.predictionLearningStats()
            if (s != null) {
                Triple(s.pairs, s.observations, s.fileBytes)
            } else {
                val file = collocationFile(context)
                val st = UserCollocationStore(file).stats()
                Triple(st.pairs, st.observations, file.takeIf { it.isFile }?.length() ?: 0L)
            }
        }
        _uiState.update {
            it.copy(
                isEnabled = enabled,
                engineAvailable = eng != null,
                modelLoaded = eng?.hasLoadedPredictionModels() ?: false,
                predictModelInstalled = predictInstalled,
                predictModelSizeBytes = predictSize,
                gramLanguage = gramLanguage,
                gramInstalled = gramInstalled,
                gramSizeBytes = gramSize,
                learningPairs = pairs,
                learningObservations = observations,
                learningFileBytes = fileBytes,
            )
        }
    }

    /** 当前方案的语法模型语言（与方案更新页同口径）：探测不到时返回 null。 */
    private suspend fun detectGrammarLanguage(): String? = withContext(Dispatchers.IO) {
        runCatching {
            Rime.runOnRimeMain {
                RimeConfig.openSchema(currentSchema().schemaId).use { config ->
                    config.getString("grammar/language")?.trim()?.takeIf { it.isNotEmpty() }
                }
            }
        }.getOrNull()
    }

    /**
     * 预测开关：写同一偏好键，候选页的开关同步变化；引擎下一轮预测即用
     * 新值（偏好监听标 dirty、预测 job 开头批量重读），关即停预测。
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        CandidateManager.setPredictionEnabled(context, enabled)
        _uiState.update { it.copy(isEnabled = enabled) }
    }

    /** 重新训练：同步落盘未写学习后销毁内存模型、从磁盘重建。 */
    fun rebuildModels(context: Context) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, statusMessage = context.getString(R.string.smart_prediction_busy))
            }
            try {
                val eng = engine()
                if (eng == null) {
                    _uiState.update {
                        it.copy(statusMessage = context.getString(R.string.smart_prediction_engine_unavailable))
                    }
                    return@launch
                }
                val ok = withContext(Dispatchers.IO) { eng.rebuildPredictionModels() }
                _uiState.update {
                    it.copy(
                        statusMessage = if (ok) {
                            context.getString(R.string.smart_prediction_retrain_done)
                        } else {
                            context.getString(R.string.smart_prediction_retrain_unavailable)
                        },
                    )
                }
                refreshInternal(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        statusMessage = context.getString(
                            R.string.smart_prediction_failed, e.message ?: "",
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    /** 清除学习数据：内存表＋磁盘文件一起清，清除后从空表重新学。 */
    fun clearLearningData(context: Context) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, statusMessage = context.getString(R.string.smart_prediction_busy))
            }
            try {
                val ok = withContext(Dispatchers.IO) {
                    val eng = engine()
                    if (eng != null) eng.clearPredictionLearning()
                    else UserCollocationStore(collocationFile(context)).clear()
                }
                _uiState.update {
                    it.copy(
                        statusMessage = if (ok) {
                            context.getString(R.string.smart_prediction_clear_done)
                        } else {
                            context.getString(R.string.smart_prediction_clear_failed)
                        },
                    )
                }
                refreshInternal(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        statusMessage = context.getString(
                            R.string.smart_prediction_failed, e.message ?: "",
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    /** 保存学习数据：引擎在时落盘内存学习；引擎未运行时磁盘即是最新，无可保存。 */
    fun saveLearningData(context: Context) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, statusMessage = context.getString(R.string.smart_prediction_busy))
            }
            try {
                val eng = engine()
                if (eng != null) {
                    withContext(Dispatchers.IO) { eng.savePredictionLearning() }
                    _uiState.update {
                        it.copy(statusMessage = context.getString(R.string.smart_prediction_save_done))
                    }
                } else {
                    _uiState.update {
                        it.copy(statusMessage = context.getString(R.string.smart_prediction_save_no_engine))
                    }
                }
                refreshInternal(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        statusMessage = context.getString(
                            R.string.smart_prediction_failed, e.message ?: "",
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    /** 导出学习数据：先同步落盘再读文件原样写出，保证导出的就是当前全部学习。 */
    fun exportLearningData(context: Context, uri: Uri) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, statusMessage = context.getString(R.string.smart_prediction_busy))
            }
            try {
                val pairs = _uiState.value.learningPairs
                val content = withContext(Dispatchers.IO) {
                    engine()?.savePredictionLearningSync()
                    val file = collocationFile(context)
                    if (file.isFile) file.readBytes() else ByteArray(0)
                }
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException(context.getString(R.string.smart_prediction_export_unwritable))
                    output.use { it.write(content) }
                }
                _uiState.update {
                    it.copy(
                        statusMessage = context.getString(R.string.smart_prediction_export_done, pairs),
                    )
                }
                refreshInternal(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        statusMessage = context.getString(
                            R.string.smart_prediction_failed, e.message ?: "",
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    /**
     * 导入学习数据：先按学习文件 TSV 解码，成功则按 merge 决定新增／替换；
     * 不是学习文件就当普通文字文件、按打过一遍来学（只新增）；
     * 两者都不是时诚实报错，不显示报错原文以外的猜测。
     */
    fun importLearningData(context: Context, uri: Uri, merge: Boolean) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBusy = true, statusMessage = context.getString(R.string.smart_prediction_busy))
            }
            try {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { readCappedBytes(it) }
                        ?: throw IllegalArgumentException(
                            context.getString(R.string.smart_prediction_import_unreadable),
                        )
                } ?: throw IllegalArgumentException(
                    context.getString(R.string.smart_prediction_file_too_large),
                )
                val message = withContext(Dispatchers.IO) {
                    importText(context, bytes.toString(Charsets.UTF_8), merge)
                }
                _uiState.update { it.copy(statusMessage = message) }
                refreshInternal(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        statusMessage = context.getString(
                            R.string.smart_prediction_failed, e.message ?: "",
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun importText(context: Context, text: String, merge: Boolean): String {
        val tsvEntries = UserCollocationStore.entriesFromTsv(text)
        if (tsvEntries.isNotEmpty()) {
            val imported = importEntries(context, tsvEntries, merge)
            return if (merge) {
                context.getString(R.string.smart_prediction_import_done_merge, imported)
            } else {
                context.getString(R.string.smart_prediction_import_done_replace, imported)
            }
        }
        val pairs = UserCollocationStore.pairsFromText(text)
        if (pairs.isEmpty()) {
            throw IllegalArgumentException(context.getString(R.string.smart_prediction_import_invalid))
        }
        val imported = importEntries(
            context, pairs.map { Triple(it.first, it.second, 1) }, merge = true,
        )
        return context.getString(R.string.smart_prediction_import_learned, imported)
    }

    private fun importEntries(
        context: Context,
        entries: List<Triple<String, String, Int>>,
        merge: Boolean,
    ): Int {
        val eng = engine()
        return if (eng != null) {
            val n = eng.importPredictionLearning(entries, merge)
            eng.savePredictionLearning()
            n
        } else {
            val store = UserCollocationStore(collocationFile(context))
            val n = store.importEntries(entries, merge)
            store.flushSync()
            n
        }
    }

    private fun readCappedBytes(input: InputStream): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > MAX_IMPORT_BYTES) return null
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    companion object {
        /** 学习文件大小上限（与参照实现的 32 MB 口径一致）。 */
        const val MAX_IMPORT_BYTES = 32L * 1024 * 1024

        /** 导出文件名（ASCII，见命名红线）。 */
        const val EXPORT_FILE_NAME = "hime-prediction-learning.tsv"
    }
}
