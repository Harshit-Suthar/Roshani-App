package com.example.learnhub.lms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.phase3.AssignmentEntity
import com.example.learnhub.data.phase3.QuizEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CourseSearchUiState(
    val query: String = "",
    val selectedCategory: String = "All",
    val selectedStatus: String = "All",
    val items: List<CourseEntity> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class CourseSearchViewModel(
    private val repository: CourseCatalogRepository,
    private val pageSize: Int = 10
) : ViewModel() {

    private val _uiState = MutableStateFlow(CourseSearchUiState())
    val uiState: StateFlow<CourseSearchUiState> = _uiState.asStateFlow()

    fun updateFilters(
        query: String = _uiState.value.query,
        category: String = _uiState.value.selectedCategory,
        status: String = _uiState.value.selectedStatus,
        includeArchived: Boolean = false
    ) {
        _uiState.update {
            it.copy(
                query = query,
                selectedCategory = category,
                selectedStatus = status,
                page = 0,
                isLoading = true,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            try {
                val result = repository.searchCourses(
                    query = query,
                    category = category,
                    status = status,
                    includeArchived = includeArchived,
                    page = 0,
                    pageSize = pageSize
                )
                _uiState.update {
                    it.copy(
                        items = result.items,
                        page = result.page,
                        hasMore = result.hasMore,
                        isLoading = false
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Failed to search courses.")
                }
            }
        }
    }

    fun loadNextPage(includeArchived: Boolean = false) {
        val current = _uiState.value
        if (current.isLoading || !current.hasMore) return
        val nextPage = current.page + 1
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val result = repository.searchCourses(
                    query = current.query,
                    category = current.selectedCategory,
                    status = current.selectedStatus,
                    includeArchived = includeArchived,
                    page = nextPage,
                    pageSize = pageSize
                )
                _uiState.update {
                    it.copy(
                        items = (it.items + result.items).distinctBy { c -> c.id },
                        page = result.page,
                        hasMore = result.hasMore,
                        isLoading = false
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Failed to load more courses.")
                }
            }
        }
    }
}

data class QuizAttemptUiState(
    val quizzes: List<QuizEntity> = emptyList(),
    val activeQuiz: QuizEntity? = null,
    val questions: List<StudentQuizQuestion> = emptyList(),
    val selectedOptionByQuestionId: Map<String, String> = emptyMap(),
    val lastResult: QuizAttemptSummary? = null,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null
)

class QuizRunnerViewModel(
    private val quizRepository: QuizRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(QuizAttemptUiState())
    val uiState: StateFlow<QuizAttemptUiState> = _uiState.asStateFlow()

    fun startQuiz(quiz: QuizEntity) {
        _uiState.update {
            it.copy(
                activeQuiz = quiz,
                questions = emptyList(),
                selectedOptionByQuestionId = emptyMap(),
                lastResult = null,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val loaded = quizRepository.getStudentQuizQuestions(quiz.id)
            _uiState.update { it.copy(questions = loaded) }
        }
    }

    fun selectOption(questionId: String, optionId: String) {
        _uiState.update {
            it.copy(selectedOptionByQuestionId = it.selectedOptionByQuestionId + (questionId to optionId))
        }
    }

    fun submitActiveQuiz(userEmail: String, userId: String?, userRole: String?) {
        val quiz = _uiState.value.activeQuiz ?: return
        if (_uiState.value.isSubmitting) return
        _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
        viewModelScope.launch {
            when (
                val result = quizRepository.submitQuizAttempt(
                    userEmail = userEmail,
                    userId = userId,
                    userRole = userRole,
                    quizId = quiz.id,
                    selectedOptionByQuestionId = _uiState.value.selectedOptionByQuestionId,
                    preferServerGrading = true
                )
            ) {
                is LmsResult.Success -> _uiState.update {
                    it.copy(lastResult = result.data, isSubmitting = false)
                }
                is LmsResult.Failure -> _uiState.update {
                    it.copy(errorMessage = result.message, isSubmitting = false)
                }
            }
        }
    }

    fun clearActiveQuiz() {
        _uiState.update {
            it.copy(
                activeQuiz = null,
                questions = emptyList(),
                selectedOptionByQuestionId = emptyMap(),
                lastResult = null,
                errorMessage = null
            )
        }
    }
}

data class AssignmentListUiState(
    val query: String = "",
    val items: List<AssignmentEntity> = emptyList(),
    val isLoading: Boolean = false,
    val message: String? = null,
    val errorMessage: String? = null
)

class AssignmentViewModel(
    private val assignmentRepository: AssignmentRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AssignmentListUiState())
    val uiState: StateFlow<AssignmentListUiState> = _uiState.asStateFlow()

    fun refresh(courseId: String?, query: String, publishedOnly: Boolean) {
        _uiState.update { it.copy(query = query, isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val res = assignmentRepository.searchAssignments(
                    courseId = courseId,
                    query = query,
                    publishedOnly = publishedOnly,
                    page = 0,
                    pageSize = 50
                )
                _uiState.update { it.copy(items = res.items, isLoading = false) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, errorMessage = e.message) }
            }
        }
    }
}
