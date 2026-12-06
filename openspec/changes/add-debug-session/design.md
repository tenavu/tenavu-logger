# Design

- The extra line is built from the inputs of the original, derived again at severity `DEBUG`: masking, size limit and the rules for reading a payload are the existing ones. It never calls what takes or records (`FlowStarts.take`, stage and call recording, `BusinessKeys.end`), so duration, summary and key are those of the original.
- The gate is the logger `tenavu.logger.debug` at `DEBUG`, asked first: with it off nothing is read, matched or counted. Then the session (a clock compare), then the match.
- Matching, cheapest first: the correlation id is on every event and needs no state; the business key is compared with the value the event carries in `tenavu.business.key`; the client id is read at the start point (written or automatic, also while held, and below the level) and the mark held beside the business key, found by the event id, in the same bounded memory. An entry evicted ends the match silently. With no business key or client id configured nothing is looked up.
- A held automatic start captures its extras when it is handled, before the flow reads the inbound stream.
- `log-to-target` writes the extra line and never returns it or puts it in the target.
