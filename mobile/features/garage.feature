Feature: Garage
  Scenario: An approved claim resolves itself
    Given I have a pending claim row for a VIN
    When my garage list contains that VIN
    Then the claim row is gone and the vehicle is in the car list

  Scenario: The odometer comes from the latest entry
    Given a car with entries at 100 km, confirmed and 200 km, documented
    When I open the app
    Then the home screen shows "200 km" with no evidence badge next to it

  Scenario: A car with no history
    Given a car with no entries
    Then the home screen shows "No records yet"

  Scenario: The car screen holds only what recurs
    Given a car with history and fill-ups
    When I open the app
    Then the car screen shows "Add fuel", the Fuel card with "6.5 L/100 km" and the Deadlines row
    And it does not show "Add Record", "Create passport", a History heading or "Scan an invoice"
    When I tap the Fuel card
    Then the fuel screen opens
    When I go back and tap "Add fuel"
    Then the add-fuel form opens

  Scenario: The Fuel card compares with the 6 months before
    Given a car whose average went from 6.8 to 6.5 L/100 km
    When I open the app
    Then the Fuel card shows "0.3 less than the 6 months before" and "0.42 RON/km · 6 months"

  Scenario: A hybrid's Fuel card names the fuel it shows
    Given a hybrid with more petrol than electric fill-ups
    When I open the app
    Then the Fuel card shows "6.5 L/100 km · Petrol"
    And it shows nothing in kWh

  Scenario Outline: Fuel card without a number to show
    Given a car with <fillUps>
    When I open the app
    Then the Fuel card reads "<text>" and shows no number

    Examples:
      | fillUps                             | text                             |
      | no fill-ups                         | Log your first fill-up           |
      | fill-ups but no consumption         | Needs 2 full tanks               |
      | only fill-ups older than 6 months   | No fill-ups in the last 6 months |

  Scenario: The Fuel card's bars run oldest to newest
    Given a car whose stats list its fill-ups newest first
    When I open the app
    Then the bars run oldest to newest and only the newest is in the brand colour

  Scenario: The Fuel card says when fuel data cannot be loaded
    Given the fuel stats cannot be loaded
    When I open the app
    Then the Fuel card reads "We couldn't load your fuel data" and shows no number

  Scenario Outline: Deadlines row names the most urgent document
    Given a car whose <document>
    When I open the app
    Then the Deadlines row reads "<value>" in the <tone> colour

    Examples:
      | document                    | value          | tone      |
      | ITP expires in 12 days      | ITP in 12 days | warning   |
      | RCA expired 2 days ago      | RCA expired    | danger    |
      | documents are all far away  | All up to date | ink-muted |

  Scenario: The Deadlines row opens Document status
    Given a car whose ITP expires in 12 days
    When I tap the Deadlines row
    Then Document status opens

  Scenario: Filing the same claim twice shows one row
    Given I have a pending claim row for a VIN
    When I register that VIN and the API answers 202 with the same claim id
    Then I see one pending claim row

  Scenario Outline: Withdrawing removes the row
    Given I have a pending claim row for a VIN
    When I withdraw it and the API answers <answer>
    Then the row is gone

    Examples:
      | answer                  |
      | 204                     |
      | 409 "claim-not-pending" |
      | 404 "claim-not-found"   |

  Scenario: Offline garage
    Given my garage has loaded
    When the connection drops
    Then I see the offline banner and my car is still shown
