package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.TaskCategory
import com.example.data.TaskEntity
import com.example.data.TaskPriority
import com.example.data.TaskRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class TaskFilter(val label: String) {
    ALL("All"),
    PENDING("Active"),
    COMPLETED("Done")
}

enum class TaskSortOrder(val label: String) {
    DATE_NEWEST("Newest"),
    PRIORITY("Priority"),
    ALPHABETICAL("A-Z")
}

data class TodoUiState(
    val tasks: List<TaskEntity> = emptyList(),
    val filter: TaskFilter = TaskFilter.ALL,
    val selectedCategory: String? = null,
    val searchQuery: String = "",
    val sortOrder: TaskSortOrder = TaskSortOrder.DATE_NEWEST,
    val totalCount: Int = 0,
    val completedCount: Int = 0,
    val activeCount: Int = 0,
    val completionPercentage: Float = 0f
)

class TodoViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: TaskRepository

    private val _filter = MutableStateFlow(TaskFilter.ALL)
    private val _selectedCategory = MutableStateFlow<String?>(null)
    private val _searchQuery = MutableStateFlow("")
    private val _sortOrder = MutableStateFlow(TaskSortOrder.DATE_NEWEST)
    private var lastDeletedTask: TaskEntity? = null

    init {
        val taskDao = AppDatabase.getDatabase(application).taskDao()
        repository = TaskRepository(taskDao)
    }

    val uiState: StateFlow<TodoUiState> = combine(
        repository.allTasks,
        _filter,
        _selectedCategory,
        _searchQuery,
        _sortOrder
    ) { allTasks: List<TaskEntity>, filter: TaskFilter, category: String?, query: String, sort: TaskSortOrder ->
        val total = allTasks.size
        val completed = allTasks.count { it.isCompleted }
        val active = total - completed
        val percentage = if (total > 0) completed.toFloat() / total.toFloat() else 0f

        val filtered = allTasks
            .filter { task ->
                when (filter) {
                    TaskFilter.ALL -> true
                    TaskFilter.PENDING -> !task.isCompleted
                    TaskFilter.COMPLETED -> task.isCompleted
                }
            }
            .filter { task ->
                category == null || task.category.equals(category, ignoreCase = true)
            }
            .filter { task ->
                query.isBlank() || task.title.contains(query, ignoreCase = true) ||
                        task.description.contains(query, ignoreCase = true)
            }
            .let { list ->
                when (sort) {
                    TaskSortOrder.DATE_NEWEST -> list.sortedWith(
                        compareBy<TaskEntity> { it.isCompleted }
                            .thenByDescending { it.createdAt }
                    )
                    TaskSortOrder.PRIORITY -> list.sortedWith(
                        compareBy<TaskEntity> { it.isCompleted }
                            .thenByDescending { TaskPriority.fromString(it.priority).level }
                            .thenByDescending { it.createdAt }
                    )
                    TaskSortOrder.ALPHABETICAL -> list.sortedWith(
                        compareBy<TaskEntity> { it.isCompleted }
                            .thenBy { it.title.lowercase() }
                    )
                }
            }

        TodoUiState(
            tasks = filtered,
            filter = filter,
            selectedCategory = category,
            searchQuery = query,
            sortOrder = sort,
            totalCount = total,
            completedCount = completed,
            activeCount = active,
            completionPercentage = percentage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TodoUiState()
    )

    fun setFilter(filter: TaskFilter) {
        _filter.value = filter
    }

    fun setSelectedCategory(category: String?) {
        _selectedCategory.value = if (_selectedCategory.value == category) null else category
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSortOrder(sortOrder: TaskSortOrder) {
        _sortOrder.value = sortOrder
    }

    fun quickAddTask(
        title: String,
        category: TaskCategory = TaskCategory.GENERAL,
        priority: TaskPriority = TaskPriority.MEDIUM
    ) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            repository.insertTask(
                TaskEntity(
                    title = trimmed,
                    category = category.name,
                    priority = priority.name
                )
            )
        }
    }

    fun addOrUpdateTask(
        id: Long = 0,
        title: String,
        description: String = "",
        category: String = TaskCategory.GENERAL.name,
        priority: String = TaskPriority.MEDIUM.name,
        isCompleted: Boolean = false
    ) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            if (id == 0L) {
                repository.insertTask(
                    TaskEntity(
                        title = trimmed,
                        description = description.trim(),
                        category = category,
                        priority = priority,
                        isCompleted = isCompleted
                    )
                )
            } else {
                repository.updateTask(
                    TaskEntity(
                        id = id,
                        title = trimmed,
                        description = description.trim(),
                        category = category,
                        priority = priority,
                        isCompleted = isCompleted,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun toggleTaskCompletion(task: TaskEntity) {
        viewModelScope.launch {
            repository.updateTaskStatus(task.id, !task.isCompleted)
        }
    }

    fun deleteTask(task: TaskEntity) {
        lastDeletedTask = task
        viewModelScope.launch {
            repository.deleteTask(task)
        }
    }

    fun restoreLastDeletedTask() {
        val task = lastDeletedTask ?: return
        viewModelScope.launch {
            repository.insertTask(task.copy(id = 0))
            lastDeletedTask = null
        }
    }

    fun clearCompletedTasks() {
        viewModelScope.launch {
            repository.deleteCompletedTasks()
        }
    }

    fun markAllAsCompleted() {
        viewModelScope.launch {
            repository.markAllAsCompleted()
        }
    }
}
