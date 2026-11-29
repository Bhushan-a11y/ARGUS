package com.supplychainai.riskai.supplier.internal;

import com.supplychainai.riskai.document.DocumentExtractedEvent;
import com.supplychainai.riskai.document.ExtractionStatus;
import com.supplychainai.riskai.supplier.Supplier;
import com.supplychainai.riskai.supplier.SupplierRepository;
import com.supplychainai.riskai.supplier.SupplierVerificationStatus;
import com.supplychainai.riskai.supplier.SupplierVerifiedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SupplierDocumentEventListener {

    private static final Logger log = LoggerFactory.getLogger(SupplierDocumentEventListener.class);

    private final SupplierRepository supplierRepository;
    private final ApplicationEventPublisher eventPublisher;

    public SupplierDocumentEventListener(
            SupplierRepository supplierRepository,
            ApplicationEventPublisher eventPublisher) {
        this.supplierRepository = supplierRepository;
        this.eventPublisher = eventPublisher;
    }

    @ApplicationModuleListener
    @Transactional
    public void onDocumentExtracted(DocumentExtractedEvent event) {
        log.info("Received DocumentExtractedEvent: docId={}, supplierId={}, status={}",
                event.documentId(), event.supplierId(), event.status());

        if (event.supplierId() == null || event.status() != ExtractionStatus.COMPLETED) {
            return;
        }

        try {
            Long supplierId = Long.valueOf(event.supplierId());
            supplierRepository.findById(supplierId).ifPresent(supplier -> {
                if (supplier.getVerificationStatus() == SupplierVerificationStatus.PENDING) {
                    supplier.setVerificationStatus(SupplierVerificationStatus.VERIFIED);
                    Supplier updated = supplierRepository.save(supplier);
                    log.info("Supplier {} marked as VERIFIED after document extraction", supplierId);

                    eventPublisher.publishEvent(new SupplierVerifiedEvent(
                            updated.getId(),
                            updated.getEmail(),
                            updated.getVerificationStatus(),
                            "Verified via document " + event.fileName()
                    ));
                }
            });
        } catch (NumberFormatException ex) {
            log.debug("Supplier ID {} is not numeric, skipping auto-verification lookup", event.supplierId());
        }
    }
}
