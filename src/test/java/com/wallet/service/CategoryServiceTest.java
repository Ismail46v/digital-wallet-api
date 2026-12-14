package com.wallet.service;

import com.wallet.dto.request.CategoryRequest;
import com.wallet.dto.response.CategoryResponse;
import com.wallet.entity.Category;
import com.wallet.entity.CategoryType;
import com.wallet.exception.CategoryInUseException;
import com.wallet.exception.DuplicateResourceException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.mapper.CategoryMapper;
import com.wallet.repository.CategoryRepository;
import com.wallet.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Spy
    private CategoryMapper categoryMapper = Mappers.getMapper(CategoryMapper.class);

    @InjectMocks
    private CategoryService categoryService;

    @Test
    void createTrimsNameAndSavesCategory() {
        when(categoryRepository.existsByNameIgnoreCase("Groceries")).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(Category.class))).thenAnswer(invocation -> {
            Category c = invocation.getArgument(0);
            c.setId(3L);
            return c;
        });

        CategoryResponse response = categoryService.create(new CategoryRequest("  Groceries  ", CategoryType.EXPENSE));

        assertThat(response.id()).isEqualTo(3L);
        assertThat(response.name()).isEqualTo("Groceries");
        assertThat(response.type()).isEqualTo(CategoryType.EXPENSE);
    }

    @Test
    void createThrowsDuplicateResourceWhenNameExists() {
        when(categoryRepository.existsByNameIgnoreCase("Salary")).thenReturn(true);

        assertThatThrownBy(() -> categoryService.create(new CategoryRequest("Salary", CategoryType.INCOME)))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void findAllFiltersByTypeWhenProvided() {
        Category salary = new Category("Salary", CategoryType.INCOME);
        salary.setId(1L);
        when(categoryRepository.findAllByType(CategoryType.INCOME, Sort.by("name")))
                .thenReturn(List.of(salary));

        List<CategoryResponse> result = categoryService.findAll(CategoryType.INCOME);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().name()).isEqualTo("Salary");
    }

    @Test
    void updateThrowsDuplicateResourceWhenNameConflictsWithOtherCategory() {
        Category existing = new Category("Food", CategoryType.EXPENSE);
        existing.setId(2L);
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(existing));
        when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Rent", 2L)).thenReturn(true);

        assertThatThrownBy(() -> categoryService.update(2L, new CategoryRequest("Rent", CategoryType.EXPENSE)))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void deleteRemovesUnusedCategory() {
        Category existing = new Category("Food", CategoryType.EXPENSE);
        existing.setId(2L);
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(existing));
        when(transactionRepository.existsByCategoryId(2L)).thenReturn(false);

        categoryService.delete(2L);

        verify(categoryRepository).delete(existing);
    }

    @Test
    void deleteThrowsCategoryInUseExceptionWhenReferencedByTransactions() {
        Category existing = new Category("Food", CategoryType.EXPENSE);
        existing.setId(2L);
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(existing));
        when(transactionRepository.existsByCategoryId(2L)).thenReturn(true);

        assertThatThrownBy(() -> categoryService.delete(2L))
                .isInstanceOf(CategoryInUseException.class);

        verify(categoryRepository, never()).delete(any());
    }

    @Test
    void findByIdThrowsNotFoundWhenMissing() {
        when(categoryRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> categoryService.findById(404L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}