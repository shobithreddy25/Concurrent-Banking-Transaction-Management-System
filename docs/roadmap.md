# BankSync implementation roadmap

1. Design a MySQL double-entry journal and a versioned account model. Separate customer balances, cash clearing and isolated simulation accounts.
2. Implement identity, access control, customer and operator APIs with Spring. Share one database transaction across JPA and SQL.
3. Serialize retries by principal and key, lock accounts by ID, then verify rollback and conservation on MySQL.
4. Connect React dashboards to the API and run virtual-thread load measurements.
5. Package with Compose and automate verification. Document measured results and limitations.
