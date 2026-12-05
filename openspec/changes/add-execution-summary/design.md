# Design

- The summary is held beside the flow starts (`FlowStarts`, same bound and eviction), under the outermost start found walking up the event ids, so a start written in a referenced flow does not split it from the automatic one. It is released when that entry goes. At 20,000 stages and calls the eldest record is dropped and its start marked, so it is not begun again with part of the execution. A separate map would need its own bound and could outlive its start.
- Raw values are recorded and capped; the data policy runs once when the end event is built (contract section 2: masking is applied once). Calls come from the fields `CallFields` gives `client.end` and `producer.send`, read also when the level is off.
- A start recorded again for the same execution keeps what was recorded.
- The error is read at the end from the error object (`getEvent().getError()` on an automatic end), its location with the code the `error` event uses (`TracePointFields`). Nothing about the error is held in memory.
- The summary is where the location goes, not new fields on the end itself: the end's fields are fixed by trace point in the contract, and one object keeps what an analyst reads together.
- Names, to be settled by the contract pull request: `stages`, `calls`, `error`, `error.causes`, and the counts `stages_omitted`, `calls_omitted`, `causes_omitted`.
