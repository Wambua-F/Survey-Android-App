package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class PointOperation {
    abstract val description: String

    data class SingleInsert(val point: SurveyPoint) : PointOperation() {
        override val description: String
            get() = "Entry of point '${point.name}'"
    }

    data class SingleDelete(val point: SurveyPoint) : PointOperation() {
        override val description: String
            get() = "Deletion of point '${point.name}'"
    }

    data class BatchInsert(val points: List<SurveyPoint>, val batchLabel: String = "Batch Entry") : PointOperation() {
        override val description: String
            get() = "$batchLabel (${points.size} points)"
    }

    data class BatchDelete(val points: List<SurveyPoint>, val batchLabel: String = "Batch Deletion") : PointOperation() {
        override val description: String
            get() = "$batchLabel (${points.size} points)"
    }
}

class PointUndoManager(private val repository: SurveyRepository) {

    private val _undoStack = MutableStateFlow<List<PointOperation>>(emptyList())
    val undoStack: StateFlow<List<PointOperation>> = _undoStack.asStateFlow()

    private val _redoStack = MutableStateFlow<List<PointOperation>>(emptyList())
    val redoStack: StateFlow<List<PointOperation>> = _redoStack.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _lastUndoDescription = MutableStateFlow<String?>(null)
    val lastUndoDescription: StateFlow<String?> = _lastUndoDescription.asStateFlow()

    private val _lastRedoDescription = MutableStateFlow<String?>(null)
    val lastRedoDescription: StateFlow<String?> = _lastRedoDescription.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private fun updateState() {
        val undoList = _undoStack.value
        val redoList = _redoStack.value

        _canUndo.value = undoList.isNotEmpty()
        _canRedo.value = redoList.isNotEmpty()

        _lastUndoDescription.value = undoList.lastOrNull()?.description
        _lastRedoDescription.value = redoList.lastOrNull()?.description
    }

    suspend fun insertPoint(point: SurveyPoint): SurveyPoint {
        val rowId = repository.insert(point)
        val insertedPoint = if (point.id == 0 && rowId > 0) point.copy(id = rowId.toInt()) else point
        val op = PointOperation.SingleInsert(insertedPoint)

        _undoStack.value = _undoStack.value + op
        _redoStack.value = emptyList()
        updateState()
        return insertedPoint
    }

    suspend fun insertAllPoints(points: List<SurveyPoint>, label: String = "Batch Entry"): List<SurveyPoint> {
        if (points.isEmpty()) return emptyList()
        val rowIds = repository.insertAll(points)
        val insertedPoints = points.mapIndexed { index, pt ->
            val rId = rowIds.getOrNull(index) ?: 0L
            if (pt.id == 0 && rId > 0) pt.copy(id = rId.toInt()) else pt
        }
        val op = PointOperation.BatchInsert(insertedPoints, label)

        _undoStack.value = _undoStack.value + op
        _redoStack.value = emptyList()
        updateState()
        return insertedPoints
    }

    suspend fun deletePoint(point: SurveyPoint) {
        repository.delete(point)
        val op = PointOperation.SingleDelete(point)

        _undoStack.value = _undoStack.value + op
        _redoStack.value = emptyList()
        updateState()
    }

    suspend fun deleteAllPoints(points: List<SurveyPoint>, label: String = "Batch Deletion") {
        if (points.isEmpty()) return
        points.forEach { repository.delete(it) }
        val op = PointOperation.BatchDelete(points, label)

        _undoStack.value = _undoStack.value + op
        _redoStack.value = emptyList()
        updateState()
    }

    suspend fun undo(): Boolean {
        val stack = _undoStack.value
        if (stack.isEmpty()) return false

        val op = stack.last()
        _undoStack.value = stack.dropLast(1)

        when (op) {
            is PointOperation.SingleInsert -> {
                repository.delete(op.point)
                _statusMessage.value = "Undid entry of '${op.point.name}'"
            }
            is PointOperation.SingleDelete -> {
                repository.insert(op.point)
                _statusMessage.value = "Restored point '${op.point.name}'"
            }
            is PointOperation.BatchInsert -> {
                op.points.forEach { repository.delete(it) }
                _statusMessage.value = "Undid batch entry (${op.points.size} points)"
            }
            is PointOperation.BatchDelete -> {
                repository.insertAll(op.points)
                _statusMessage.value = "Restored batch (${op.points.size} points)"
            }
        }

        _redoStack.value = _redoStack.value + op
        updateState()
        return true
    }

    suspend fun redo(): Boolean {
        val stack = _redoStack.value
        if (stack.isEmpty()) return false

        val op = stack.last()
        _redoStack.value = stack.dropLast(1)

        when (op) {
            is PointOperation.SingleInsert -> {
                repository.insert(op.point)
                _statusMessage.value = "Redid entry of '${op.point.name}'"
            }
            is PointOperation.SingleDelete -> {
                repository.delete(op.point)
                _statusMessage.value = "Redid deletion of '${op.point.name}'"
            }
            is PointOperation.BatchInsert -> {
                repository.insertAll(op.points)
                _statusMessage.value = "Redid batch entry (${op.points.size} points)"
            }
            is PointOperation.BatchDelete -> {
                op.points.forEach { repository.delete(it) }
                _statusMessage.value = "Redid batch deletion (${op.points.size} points)"
            }
        }

        _undoStack.value = _undoStack.value + op
        updateState()
        return true
    }

    fun clearHistory() {
        _undoStack.value = emptyList()
        _redoStack.value = emptyList()
        _statusMessage.value = null
        updateState()
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
