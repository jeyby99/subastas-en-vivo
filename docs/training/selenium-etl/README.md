# GPW 19 Selenium ETL

Extract captures source records, transform normalizes and validates, and load writes the result to its destination. Use a permitted public catalog, an open dataset, or a local catalog fixture. Prefer a published API or export. For a JavaScript-rendered authorized site, Selenium WebDriver can navigate and explicitly wait for a stable list selector before recording title, source URL, timestamp and price. Use bounded retries and keep the source record for provenance.

- Bronze stores the raw snapshot and extraction timestamp.
- Silver normalizes currency and identifiers, deduplicates by source and item ID, and separates invalid records.
- Gold publishes authorized aggregates such as counts and median asking price by category.

Run twice with the same batch ID and confirm that Silver and Gold do not double-count. A reference asking price is not an accepted live bid. This is a proposal while the required scope is confirmed.

Sources: [Selenium WebDriver](https://www.selenium.dev/documentation/webdriver/) and [Medallion architecture](https://learn.microsoft.com/en-us/azure/databricks/lakehouse/medallion).
