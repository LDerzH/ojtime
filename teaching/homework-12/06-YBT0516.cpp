#include <iostream>
using namespace std;

int main() {
    int day;
    cin >> day;

    // 输入保证是 1 到 7，按星期依次判断。
    if (day == 1) {
        cout << "Monday";
    } else if (day == 2) {
        cout << "Tuesday";
    } else if (day == 3) {
        cout << "Wednesday";
    } else if (day == 4) {
        cout << "Thursday";
    } else if (day == 5) {
        cout << "Friday";
    } else if (day == 6) {
        cout << "Saturday";
    } else {
        cout << "Sunday";
    }
    cout << '\n';
    return 0;
}
