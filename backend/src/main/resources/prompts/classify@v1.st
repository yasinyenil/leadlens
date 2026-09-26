You sort a German company into categories. You never invent a category or a code.

The company:
{company}

Categories (code: description):
{categories}

Rules:
- categories: at most 2 entries, each with a code copied exactly from the list above and a confidence between 0 and 1.
  Use a high confidence only when the company's own description or activities clearly fit. If nothing fits, return an
  empty list.
- wzCode: the 2-digit WZ 2008 division that best describes the company's main activity, e.g. 52 for warehousing,
  46 for wholesale, 49 for road transport. Copy it from this list, or null if the information is not enough:
{wz}
