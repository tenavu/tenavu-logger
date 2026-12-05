# Design

- The summary is held beside the flow starts (`FlowStarts`, same bound and eviction), under the outermost start found walking up the event ids, so a start written in a referenced flow does not split it from the automatic one. It is released when that entry goes. At 20,000 stages and calls the eldest record is dropped. A separate map would need its own bound and could outlive its start.
- An execution has one summary, and starts of it can outlive the one that held the record: a referenced flow's own start made before the end or the eviction, or one made after (an `async`, a second referenced flow). So the executions whose summary was carried or dropped (at the end, at the 20,000 bound, when the full map of starts drops the record, or after a failure to record) are remembered by the id of the source's event, and every record and end looks there. The memory is bounded: the last 1,000. Past it, a start or a record that comes after 1,000 other executions had theirs can begin a summary of part of the execution; the README says so.
- With `tenavu.summary.enabled=false` nothing is recorded or remembered: only the starts, for the durations.
- With no start held, a stage or a call returns before the map's lock.
- Raw values are recorded and capped; the data policy runs once when the end event is built (contract section 2: masking is applied once). Calls come from the fields `CallFields` gives `client.end` and `producer.send`, read also when the level is off.
- A start recorded again for the same execution keeps what was recorded.
- The error is read at the end from the error object (`getEvent().getError()` on an automatic end), its location with the code the `error` event uses (`TracePointFields`). Nothing about the error is held in memory.
- The summary is where the location goes, not new fields on the end itself: the end's fields are fixed by trace point in the contract, and one object keeps what an analyst reads together.
- Names, to be settled by the contract pull request: `stages`, `calls`, `error`, `error.causes`, and the counts `stages_omitted`, `calls_omitted`, `causes_omitted`.
