# Design

- The summary is held beside the flow start of the execution (`FlowStarts`, same key, same bound and eviction), found by the same ancestor walk of event ids, and taken with it at the end. A separate map would need its own bound and could outlive its start.
- Raw values are recorded, capped, and masked once when the end event is built (contract section 2: masking is applied once). Calls come from the fields `CallFields` gives `client.end` and `producer.send`, read also when the level is off.
- A start recorded again for the same execution keeps what was recorded.
