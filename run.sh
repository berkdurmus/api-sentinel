#!/bin/bash

# API Sentinel Runner Script
# This script provides convenient shortcuts for common API Sentinel operations

set -e

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

# Function to print colored output
print_color() {
    printf "${2}${1}${NC}\n"
}

# Function to show usage
show_help() {
    echo "API Sentinel - Intelligent API Testing Tool"
    echo ""
    echo "Usage: ./run.sh [command] [options]"
    echo ""
    echo "Commands:"
    echo "  generate    Generate test cases from OpenAPI spec"
    echo "  test        Run API tests"
    echo "  validate    Validate OpenAPI specification"
    echo "  analyze     Analyze API responses"
    echo "  build       Build the project"
    echo "  clean       Clean build artifacts"
    echo "  repl        Start REPL for development"
    echo "  help        Show this help message"
    echo ""
    echo "Examples:"
    echo "  ./run.sh generate -s api.yaml -o tests.edn"
    echo "  ./run.sh test -t tests.edn -e https://api.example.com"
    echo "  ./run.sh validate -s api.yaml"
    echo ""
}

# Check if Leiningen is installed
check_lein() {
    if ! command -v lein &> /dev/null; then
        print_color "Error: Leiningen is not installed. Please install it first." "$RED"
        echo "Visit: https://leiningen.org/#install"
        exit 1
    fi
}

# Main command processing
case "$1" in
    generate)
        check_lein
        shift
        print_color "Generating test cases..." "$GREEN"
        lein run generate "$@"
        ;;
    
    test)
        check_lein
        shift
        print_color "Running tests..." "$GREEN"
        lein run test "$@"
        ;;
    
    validate)
        check_lein
        shift
        print_color "Validating OpenAPI spec..." "$GREEN"
        lein run validate "$@"
        ;;
    
    analyze)
        check_lein
        shift
        print_color "Analyzing API responses..." "$GREEN"
        lein run analyze "$@"
        ;;
    
    build)
        check_lein
        print_color "Building API Sentinel..." "$YELLOW"
        lein uberjar
        print_color "Build complete! JAR file created in target/uberjar/" "$GREEN"
        ;;
    
    clean)
        check_lein
        print_color "Cleaning build artifacts..." "$YELLOW"
        lein clean
        rm -rf test-reports/ reports/ generated-tests.*
        print_color "Clean complete!" "$GREEN"
        ;;
    
    repl)
        check_lein
        print_color "Starting REPL..." "$GREEN"
        lein repl
        ;;
    
    test-lib)
        check_lein
        print_color "Running library tests..." "$GREEN"
        lein test
        ;;
    
    demo)
        check_lein
        print_color "Running demo with sample API..." "$YELLOW"
        
        # Generate tests from sample spec
        print_color "Step 1: Generating tests from sample OpenAPI spec..." "$GREEN"
        lein run generate -s examples/sample-openapi.yaml -o demo-tests.edn
        
        print_color "Step 2: Validating the spec..." "$GREEN"
        lein run validate -s examples/sample-openapi.yaml
        
        print_color "Demo complete! Generated tests saved to demo-tests.edn" "$GREEN"
        echo ""
        echo "To run the tests against a real API, use:"
        echo "  ./run.sh test -t demo-tests.edn -e YOUR_API_URL"
        ;;
    
    help|--help|-h|"")
        show_help
        ;;
    
    *)
        print_color "Unknown command: $1" "$RED"
        echo ""
        show_help
        exit 1
        ;;
esac
