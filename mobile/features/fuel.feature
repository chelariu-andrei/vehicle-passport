Feature: Fuel and cost per km

  Scenario: A fill-up is added from the car screen without a unit price
    Given a diesel car with no fill-ups
    When I open Fuel from the car screen
    And I add a fill-up of 38.2 litres for 312 at 84210 km
    Then the fill-up is saved with quantity 38.2, total 312 and no unit price

  Scenario: An electric car counts energy and asks how it was charged
    Given an electric car with no fill-ups
    When I open the new fill-up form
    Then I see the energy field and the charging choice
    And I do not see the fuel grade choice

  Scenario: A partial fill-up produces no consumption
    Given a diesel car with a full tank at 10000 km and a partial fill-up at 10300 km
    When I open Fuel
    Then no consumption is shown anywhere

  Scenario: The alert card appears when the server reports a sudden increase
    Given the server reports consumption of 8.4 against 6.9 usual
    When I open Fuel
    Then I read the alert with both numbers

  Scenario: Grade comparison only with server data
    Given the server reports no grade comparison
    When I open Fuel
    Then I do not see the Standard vs Premium card

  Scenario: Fuel reports
    Given a diesel car whose server reports six months of fuel statistics
    When I open Fuel
    Then 6 mo is selected in the period control
    And I read the average consumption 6.5 with "0.3 less than the 6 months before"
    And I see the tiles Cost per km, This month with a projection and Price / L with its change
    And I see the Spent per month chart
    And there is no plus in the app bar and the footer offers Add fuel

  Scenario: Fill-ups load as you scroll
    Given a diesel car with 35 fill-ups
    When I open Fuel
    Then the caption says older fill-ups load as you scroll and there is no Load more button
    And scrolling to the end loads the next page

  Scenario: Log a fill-up with the receipt
    Given a diesel car whose last reading is 122000 km after fill-ups every 500 km
    When I open the new fill-up form
    And I tap the amount and press 2 4 5 . 5 0 on the pad
    Then the amount reads "245.50"
    When I press "Next: litres" and type 38.20
    Then the price shows "6.43" with "Worked out for you"
    When I tap the suggested odometer "122,500" to accept it
    And I save the fill-up
    Then the fill-up is sent with total 245.5, quantity 38.2, odometer 122500 and a full tank

  Scenario: Shortcut chips
    Given a diesel car with a previous fill-up of 238.00
    When I open the new fill-up form
    And I tap the chip "Same as last time · 238.00"
    Then the amount reads "238.00"

  Scenario: Topped up partly
    Given a diesel car whose last reading is 122000 km after fill-ups every 500 km
    When I open the new fill-up form
    And I fill in 245.50 for 38.20 litres and accept the suggested odometer
    And I tap the tank gauge
    Then it says "Topped up partly"
    When I save the fill-up
    Then the fill-up is sent as a partial tank

  Scenario: Suggestion must be accepted
    Given a diesel car whose last reading is 122000 km after fill-ups every 500 km
    When I open the new fill-up form
    And I fill in 245.50 for 38.20 litres without touching the odometer
    Then the odometer shows the suggestion 122500, marked Suggested
    And Save fill-up stays disabled

  Scenario: Backdated fill-up
    Given a diesel car whose last reading is 122000 km after fill-ups every 500 km
    When I open the new fill-up form
    And I pick a date before the newest fill-up
    Then no odometer suggestion is shown and the reading must be typed

  Scenario: Edit opens ready
    Given a diesel car with a fill-up of 40 litres for 300 at 12000 km
    When I open that fill-up
    Then I see its values with no number pad open
    And the footer offers Save fill-up and a quiet Delete fill-up

  Scenario: A first fill-up has an empty odometer
    Given a diesel car with no fill-ups
    When I open the new fill-up form
    Then the odometer is empty and asks for the reading

  Scenario: Saved sheet with consumption
    Given a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks
    When I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Fuel screen
    Then the saved sheet shows 6.1 with "0.4 lower than your average" and "Your lightest tank in six fill-ups."
    And it shows the cost per km 0.39 and 626 km since the last fill-up
    When I press Done
    Then I am back on the Fuel screen

  Scenario: Saved sheet leads to the fuel history
    Given a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks
    When I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Fuel screen
    And I press See fuel history
    Then I am on the Fuel screen

  Scenario: Saved sheet without consumption
    Given a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks
    When I add a partial fill-up of 20 litres for 130 at 121300 km from the Fuel screen
    Then the saved sheet shows the totals and "Consumption appears after your next full tank."
    And it shows no consumption, comparison, bars or facts

  Scenario: A first fill-up has nothing to compare
    Given a diesel car with no fill-ups
    When I add a fill-up of 38.2 litres for 245.5 at 84210 km from the Fuel screen
    Then the saved sheet shows the totals and "Consumption appears after your next full tank."
    And it shows no consumption, comparison, bars or facts

  Scenario: Stats refetch fails
    Given a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks
    And the statistics fail to load after saving
    When I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Fuel screen
    Then the saved sheet shows 6.1 and the totals
    And the comparison and bars are absent

  Scenario: Done returns to the Car screen when the flow started there
    Given a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks
    When I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Car screen
    And I press Done
    Then I am back on the Car screen

  Scenario: See fuel history reaches Fuel when the flow started on the Car screen
    Given a diesel car with a last reading of 121000 km and statistics averaging 6.5 over six tanks
    When I add a fill-up of 38.2 litres for 245.5 at 121626 km from the Car screen
    And I press See fuel history
    Then I am on the Fuel screen
