#include <iostream>
using namespace std;

int main() {
    int year, month;
    cin >> year >> month;

    if (month == 2) {
        bool isLeapYear =
            year % 400 == 0 || (year % 4 == 0 && year % 100 != 0);
        if (isLeapYear) {
            cout << 29;
        } else {
            cout << 28;
        }
    } else if (month == 4 || month == 6 || month == 9 || month == 11) {
        cout << 30;
    } else {
        cout << 31;
    }
    cout << '\n';
    return 0;
}
