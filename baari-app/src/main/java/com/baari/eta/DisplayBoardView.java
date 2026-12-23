package com.baari.eta;

import com.baari.queue.DisplayBoard;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * The waiting-room TV: the queue module's board plus the wait of someone who joins now.
 *
 * @param typicalWait null unless the queue is open and a doctor is serving
 * @param doctorStartsAt as in {@link JoinQueueView}
 */
public record DisplayBoardView(@JsonUnwrapped DisplayBoard board, EtaDisplay typicalWait, String doctorStartsAt) {}
