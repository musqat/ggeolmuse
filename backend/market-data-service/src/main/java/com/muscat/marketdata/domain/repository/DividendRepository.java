package com.muscat.marketdata.domain.repository;

import com.muscat.marketdata.domain.entity.Dividend;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

// Dividend Repository
@Repository
public interface DividendRepository extends JpaRepository<Dividend, Long>, DividendRepositoryCustom {

}
