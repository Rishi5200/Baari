package com.baari.eta;

import com.baari.queue.PublicQueueView;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * What a patient sees before joining: the queue module's view plus the wait they would have if they
 * joined now. The queue's fields stay at the top level of the JSON.
 *
 * @param typicalWait null unless the queue is open and a doctor is serving
 */
public record JoinQueueView(@JsonUnwrapped PublicQueueView queue, EtaDisplay typicalWait) {}
