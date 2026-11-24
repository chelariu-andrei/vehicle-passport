Feature: Full timeline

  Scenario: History tab
    Given I own two cars and the first has a service
    When I open the History tab
    Then I see the first car's records under "History · 1 record", with no Back button
    When I choose "Add Record"
    Then the record form opens for the first car
    When I go back and switch to the second car
    Then the History tab lists the second car's records

  Scenario: History tab with no car
    Given I have no cars
    When I open the History tab
    Then I see "Add your first car" and "Add a car"

  Scenario: The old timeline link still works
    Given a car with events
    When I open its timeline link
    Then the Timeline screen opens for that car

  Scenario: Events sit on a rail, newest first, grouped by year
    Given the API returns events from 2024 and 2026
    When I open the full timeline
    Then I see the 2026 group above 2024
    And each event has a dot in its type colour on the rail

  Scenario: Picking a year filters the list and the summary
    Given the summary lists years 2026, 2025
    When I pick 2025
    Then the timeline and the summary are requested with from=2025-01-01 and to=2025-12-31

  Scenario: Type and component filters combine
    When I filter by type Insurance and component Brakes
    Then the requests carry type=INSURANCE and component=BRAKES
    And the filter chips show their counts

  Scenario: Nothing matches
    Given the filtered timeline is empty
    Then I see "No records match these filters"
    And "Clear filters" resets every filter

  Scenario: Costs per currency
    Given the summary has 350 RON and 40 EUR
    Then the summary card shows "350 RON · 40 EUR"

  Scenario: Kilometres not known
    Given the summary distance is empty
    Then the card shows "—" with "needs two odometer readings"

  Scenario: The summary fails but the list works
    Given the summary request fails
    Then the summary card offers retry
    And the events are still listed

  Scenario: Only the current policy shows a marker
    Given an RCA marked SUPERSEDED and an RCA marked EXPIRING in 12 days
    Then only the newer RCA shows "Expires in 12 days"

  Scenario: A failed page offers a retry
    Given the timeline has more than one page and the second page fails once
    When I scroll to the end of the list
    Then the list ends with "Couldn't load more records" and a retry
    And retrying loads the next page
