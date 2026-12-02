package com.agrostore.customers.repository;

import com.agrostore.customers.persistence.CustomerCrop;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CustomerCropRepository extends JpaRepository<CustomerCrop, Long> {

    @Query("SELECT cc FROM CustomerCrop cc JOIN FETCH cc.customer WHERE cc.customer.id = :customerId")
    List<CustomerCrop> findByCustomerId(@Param("customerId") Long customerId);

    void deleteByCustomerId(Long customerId);

    @Query("SELECT cc FROM CustomerCrop cc JOIN FETCH cc.customer " +
           "WHERE cc.expectedHarvestMonth IN :months")
    List<CustomerCrop> findByExpectedHarvestMonthIn(@Param("months") List<Integer> months);

    @Query("SELECT cc FROM CustomerCrop cc JOIN FETCH cc.customer WHERE cc.customer.id IN :ids")
    List<CustomerCrop> findByCustomerIdIn(@Param("ids") List<Long> customerIds);
}
