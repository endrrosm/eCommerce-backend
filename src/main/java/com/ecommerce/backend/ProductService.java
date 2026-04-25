package com.ecommerce.backend; 

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
public class ProductService {

    @Autowired
    private ProductRepository productRepository;

    public Page<Product> getAllProducts(Long categoryId, String searchTerm, int page, int size, String sortParam) {
        
        Sort sort = Sort.unsorted();

        if (sortParam != null && !sortParam.equals("default") && sortParam.contains(",")) {
            String[] sortSplit = sortParam.split(",");
            if (sortSplit.length == 2) {
                String sortBy = sortSplit[0];       
                String sortDirection = sortSplit[1];

                if (sortDirection.equalsIgnoreCase("asc")) {
                    sort = Sort.by(sortBy).ascending();
                } else {
                    sort = Sort.by(sortBy).descending();
                }
            }
        }

        Pageable pageable = PageRequest.of(page, size, sort);

        if (categoryId != null && searchTerm != null && !searchTerm.trim().isEmpty()) {
            return productRepository.findByCategoryIdAndNameContainingIgnoreCase(categoryId, searchTerm.trim(), pageable);
        }
        if (searchTerm != null && !searchTerm.trim().isEmpty()) {
            return productRepository.findByNameContainingIgnoreCase(searchTerm.trim(), pageable);
        }
        if (categoryId != null) {
            return productRepository.findByCategoryId(categoryId, pageable);
        }

        return productRepository.findAll(pageable);
    }
}