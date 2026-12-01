package com.portfolio.wallet.repository;

import com.portfolio.wallet.model.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    Page<LedgerEntry> findByWalletIdOrderByIdDesc(Long walletId, Pageable pageable);

    List<LedgerEntry> findByTransferIdOrderByIdAsc(Long transferId);

    @Query("select coalesce(sum(e.signedAmountCents), 0) from LedgerEntry e where e.walletId = :walletId")
    long sumSignedAmountByWalletId(@Param("walletId") Long walletId);

    @Query("select coalesce(sum(e.signedAmountCents), 0) from LedgerEntry e where e.transferId is not null")
    long sumAllTransferEntries();
}
