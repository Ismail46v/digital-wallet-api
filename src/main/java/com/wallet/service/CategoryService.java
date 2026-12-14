package com.wallet.service;

import com.wallet.dto.request.CategoryRequest;
import com.wallet.dto.response.CategoryResponse;
import com.wallet.entity.Category;
import com.wallet.entity.CategoryType;
import com.wallet.exception.CategoryInUseException;
import com.wallet.exception.DuplicateResourceException;
import com.wallet.exception.InvalidRequestException;
import com.wallet.exception.ResourceNotFoundException;
import com.wallet.mapper.CategoryMapper;
import com.wallet.repository.CategoryRepository;
import com.wallet.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;
    private final CategoryMapper categoryMapper;

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        String name = normalizeName(request.name());
        if (categoryRepository.existsByNameIgnoreCase(name)) {
            throw duplicate(name, null);
        }
        Category category = new Category(name, request.type());
        return categoryMapper.toResponse(saveAndFlush(category));
    }

    public List<CategoryResponse> findAll(CategoryType type) {
        Sort sort = Sort.by("name");
        List<Category> categories = type == null
                ? categoryRepository.findAll(sort)
                : categoryRepository.findAllByType(type, sort);
        return categoryMapper.toResponses(categories);
    }

    public CategoryResponse findById(Long id) {
        return categoryMapper.toResponse(getCategory(id));
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = getCategory(id);
        String name = normalizeName(request.name());
        if (!name.equalsIgnoreCase(category.getName()) && categoryRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw duplicate(name, null);
        }
        category.setName(name);
        category.setType(request.type());
        return categoryMapper.toResponse(saveAndFlush(category));
    }

    @Transactional
    public void delete(Long id) {
        Category category = getCategory(id);
        if (transactionRepository.existsByCategoryId(id)) {
            throw new CategoryInUseException(id);
        }
        categoryRepository.delete(category);
    }

    static String normalizeName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new InvalidRequestException("Category name must not be blank");
        }
        return rawName.trim();
    }

    private Category getCategory(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category", id));
    }

    private Category saveAndFlush(Category category) {
        try {
            return categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException ex) {
            throw duplicate(category.getName(), ex);
        }
    }

    private static DuplicateResourceException duplicate(String name, Throwable cause) {
        String message = "Category '%s' already exists".formatted(name);
        return cause == null ? new DuplicateResourceException(message) : new DuplicateResourceException(message, cause);
    }
}