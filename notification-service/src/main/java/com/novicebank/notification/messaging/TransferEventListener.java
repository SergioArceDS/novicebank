package com.novicebank.notification.messaging;

import com.novicebank.notification.service.NoticeIntakeService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class TransferEventListener {

    private static final Logger log = LoggerFactory.getLogger(TransferEventListener.class);

    private final TransferEventReader reader;
    private final NoticeIntakeService intake;

    TransferEventListener(TransferEventReader reader, NoticeIntakeService intake) {
        this.reader = reader;
        this.intake = intake;
    }

    @KafkaListener(id = "transfer-events", idIsGroup = false,
            topics = "${novicebank.messaging.transfer-events-topic}")
    void onEvent(ConsumerRecord<String, String> record) {
        reader.read(record.value()).ifPresentOrElse(intake::accept,
                () -> log.debug("Ignored record {}-{}@{}: its type has no notice", record.topic(),
                        record.partition(), record.offset()));
    }
}
