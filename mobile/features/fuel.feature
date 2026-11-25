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
