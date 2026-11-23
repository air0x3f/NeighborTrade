package com.neighbortrade.module.product.service;

import com.neighbortrade.module.product.dto.CategoryNodeResponse;
import com.neighbortrade.module.product.entity.Category;
import com.neighbortrade.module.product.repository.CategoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;

    public CategoryService(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Transactional(readOnly = true)
    public List<CategoryNodeResponse> getPublicTree() {
        return buildPublicTree().roots();
    }

    @Transactional(readOnly = true)
    public Set<Long> getPublicCategoryIds() {
        return buildPublicTree().publicIds();
    }

    private PublicTree buildPublicTree() {
        List<Category> all = categoryRepository.findAllByOrderBySortOrderAscIdAsc();
        Map<Long, Category> byId = new LinkedHashMap<>();
        for (Category category : all) {
            byId.put(category.getId(), category);
        }

        Map<Long, Boolean> memo = new HashMap<>();
        Set<Long> publicIds = new HashSet<>();
        for (Category category : all) {
            if (isPublicCategory(category, byId, new HashSet<>(), memo)) {
                publicIds.add(category.getId());
            }
        }

        Map<Long, NodeBuilder> nodes = new LinkedHashMap<>();
        for (Category category : all) {
            if (publicIds.contains(category.getId())) {
                nodes.put(category.getId(), new NodeBuilder(category));
            }
        }

        List<NodeBuilder> rootBuilders = new ArrayList<>();
        for (Category category : all) {
            NodeBuilder node = nodes.get(category.getId());
            if (node == null) {
                continue;
            }
            if (category.getParentId() == null) {
                rootBuilders.add(node);
                continue;
            }
            NodeBuilder parent = nodes.get(category.getParentId());
            if (parent != null) {
                parent.children.add(node);
            }
            // A non-null but non-public parent means this node cannot be public;
            // defensively skip it rather than creating an orphan root.
        }

        List<CategoryNodeResponse> roots = rootBuilders.stream()
                .map(NodeBuilder::toResponse)
                .toList();
        return new PublicTree(roots, Set.copyOf(publicIds));
    }

    private boolean isPublicCategory(Category category,
                                     Map<Long, Category> byId,
                                     Set<Long> visiting,
                                     Map<Long, Boolean> memo) {
        if (!category.isActive()) {
            return false;
        }
        Boolean known = memo.get(category.getId());
        if (known != null) {
            return known;
        }
        if (!visiting.add(category.getId())) {
            // A cycle cannot be exposed publicly.
            return false;
        }

        Long parentId = category.getParentId();
        boolean publicCategory = parentId == null
                || (byId.containsKey(parentId)
                && isPublicCategory(byId.get(parentId), byId, visiting, memo));

        visiting.remove(category.getId());
        memo.put(category.getId(), publicCategory);
        return publicCategory;
    }

    private record PublicTree(List<CategoryNodeResponse> roots, Set<Long> publicIds) {
    }

    private static final class NodeBuilder {
        private final Category category;
        private final List<NodeBuilder> children = new ArrayList<>();

        private NodeBuilder(Category category) {
            this.category = category;
        }

        private CategoryNodeResponse toResponse() {
            List<CategoryNodeResponse> childResponses = children.stream()
                    .map(NodeBuilder::toResponse)
                    .toList();
            return new CategoryNodeResponse(
                    category.getId(),
                    category.getParentId(),
                    category.getCategoryCode(),
                    category.getName(),
                    category.getDescription(),
                    category.getSortOrder(),
                    childResponses);
        }
    }
}